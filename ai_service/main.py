"""
NECTAR 2.0 AI Microservice
FastAPI Application providing:
1. Market Intelligence (Price prediction, trend analysis)
2. Fraud Detection (Anomaly scoring, risk evaluation)
3. Adaptive Bot Strategy Recommendations
"""

import math
import time
from typing import List, Optional, Dict, Any
from fastapi import FastAPI, HTTPException
from fastapi.middleware.cors import CORSMiddleware
from pydantic import BaseModel, Field
import numpy as np

app = FastAPI(
    title="NECTAR AI Service",
    description="Intelligent market prediction and fraud assessment for NECTAR exchange",
    version="1.0.0"
)

app.add_middleware(
    CORSMiddleware,
    allow_origins=["http://127.0.0.1:8080", "http://localhost:8080"],
    allow_credentials=False,
    allow_methods=["*"],
    allow_headers=["*"],
)

# ----------------- Models & Request Schemas -----------------

class MarketIntelRequest(BaseModel):
    symbol: str = "CHIX/INR"
    current_price: float = Field(..., gt=0)
    recent_prices: Optional[List[float]] = None
    recent_volumes: Optional[List[float]] = None
    horizon_seconds: int = Field(300, gt=0, le=86400)

class MarketIntelResponse(BaseModel):
    symbol: str
    direction: str  # BULLISH, BEARISH, SIDEWAYS
    confidence: float
    reference_price: float
    predicted_price: float
    horizon_seconds: int
    features_analyzed: Dict[str, Any]
    methodology: str

class FraudDetectionRequest(BaseModel):
    user_id: Optional[int] = None
    transaction_type: str = "P2P_TRANSFER"
    amount: float = Field(..., gt=0)
    velocity_count_1h: int = 0
    total_amount_1h: float = 0.0
    ip_address: Optional[str] = "127.0.0.1"

class FraudDetectionResponse(BaseModel):
    risk_score: float
    risk_level: str  # LOW, MEDIUM, HIGH, CRITICAL
    detected_patterns: List[str]
    flagged: bool
    methodology: str

class BotRecommendationRequest(BaseModel):
    current_price: float = Field(..., gt=0)
    spread_pct: float = Field(0.01, ge=0)
    volatility_pct: float = Field(0.02, ge=0)
    recent_trade_count: int = Field(10, ge=0)

class BotRecommendationResponse(BaseModel):
    market_condition: str  # BULLISH, BEARISH, SIDEWAYS, HIGH_VOLATILITY, UNKNOWN
    recommended_strategy: str  # LIQUIDITY, MOMENTUM, CONTRARIAN, OPPORTUNISTIC
    recommendation_confidence: float
    decision_reason: Dict[str, Any]
    methodology: str

# ----------------- Endpoints -----------------

@app.get("/health")
def health_check():
    return {
        "status": "UP",
        "service": "NECTAR AI Service",
        "version": "1.0.0",
        "timestamp": int(time.time())
    }

@app.post("/api/ai/market-intelligence", response_model=MarketIntelResponse)
def analyze_market(req: MarketIntelRequest):
    # Keep only valid, positive observations. Java may have no executed trades yet.
    supplied_prices = req.recent_prices or []
    if len(supplied_prices) > 1000:
        raise HTTPException(status_code=422, detail="A maximum of 1000 recent prices is supported")

    if any(not math.isfinite(price) or price <= 0 for price in supplied_prices):
        raise HTTPException(status_code=422, detail="Recent prices must be finite positive values")

    prices = [float(price) for price in supplied_prices]
    if not prices:
        prices = [float(req.current_price)]
    elif len(prices) == 1:
        prices = [prices[0], float(req.current_price)]

    arr = np.asarray(prices, dtype=float)
    returns = np.diff(arr) / arr[:-1]
    returns = returns[np.isfinite(returns)]

    mean_return = float(np.mean(returns)) if returns.size else 0.0
    volatility = float(np.std(returns)) if returns.size > 1 else 0.0
    sample_change = float((arr[-1] - arr[0]) / arr[0]) if arr.size > 1 else 0.0

    # Blend total-window momentum with the average per-trade return.
    # Cap the forecast move to avoid extreme outputs from a small sample.
    trend_signal = (0.65 * sample_change) + (0.35 * mean_return * max(1, returns.size))
    forecast_return = float(np.clip(trend_signal, -0.02, 0.02))
    predicted_price = round(max(0.01, req.current_price * (1.0 + forecast_return)), 2)

    direction_threshold = 0.0005
    if forecast_return > direction_threshold:
        direction = "BULLISH"
    elif forecast_return < -direction_threshold:
        direction = "BEARISH"
    else:
        direction = "SIDEWAYS"

    # Confidence is a heuristic signal-strength estimate, not a calibrated probability.
    sample_factor = min(arr.size / 20.0, 1.0)
    signal_factor = min(abs(trend_signal) / 0.01, 1.0)
    confidence = 0.50 + (0.30 * sample_factor * signal_factor)
    if arr.size < 3:
        confidence = min(confidence, 0.55)

    return MarketIntelResponse(
        symbol=req.symbol,
        direction=direction,
        confidence=round(float(confidence), 4),
        reference_price=round(req.current_price, 2),
        predicted_price=predicted_price,
        horizon_seconds=req.horizon_seconds,
        features_analyzed={
            "mean_return": round(mean_return, 8),
            "volatility": round(volatility, 8),
            "pct_change_sampled": round(sample_change, 6),
            "trend_signal": round(trend_signal, 8),
            "forecast_return": round(forecast_return, 8),
            "sample_size": int(arr.size)
        },
        methodology="heuristic_rolling_momentum_volatility_forecast"
    )

@app.post("/api/ai/fraud-detection", response_model=FraudDetectionResponse)
def detect_fraud(req: FraudDetectionRequest):
    patterns = []
    risk_score = 0.05

    # Rule 1: High velocity transfer flood
    if req.velocity_count_1h > 15:
        risk_score += 0.45
        patterns.append("EXTREME_TRANSFER_VELOCITY: >15 transfers within 1 hour")
    elif req.velocity_count_1h > 8:
        risk_score += 0.25
        patterns.append("HIGH_TRANSFER_VELOCITY: >8 transfers within 1 hour")

    # Rule 2: Unusually large single transfer
    if req.amount > 500:
        risk_score += 0.35
        patterns.append(f"UNUSUALLY_LARGE_AMOUNT: {req.amount} CHIX exceeds normal retail profile")
    elif req.amount > 100:
        risk_score += 0.15
        patterns.append(f"ELEVATED_AMOUNT: {req.amount} CHIX")

    # Rule 3: Cumulative hourly volume
    if req.total_amount_1h + req.amount > 1000:
        risk_score += 0.30
        patterns.append("CUMULATIVE_VOLUME_SPIKE: >1000 CHIX in 1 hour")

    risk_score = min(max(risk_score, 0.01), 0.99)

    if risk_score >= 0.80:
        level = "CRITICAL"
        flagged = True
    elif risk_score >= 0.60:
        level = "HIGH"
        flagged = True
    elif risk_score >= 0.30:
        level = "MEDIUM"
        flagged = False
    else:
        level = "LOW"
        flagged = False

    return FraudDetectionResponse(
        risk_score=round(risk_score, 4),
        risk_level=level,
        detected_patterns=patterns,
        flagged=flagged,
        methodology="heuristic_threshold_rules"
    )

@app.post("/api/ai/bot-recommendations", response_model=BotRecommendationResponse)
def recommend_strategy(req: BotRecommendationRequest):
    reasons = {}

    if req.volatility_pct > 0.05:
        condition = "HIGH_VOLATILITY"
        strategy = "OPPORTUNISTIC"
        conf = 0.85
        reasons["market_state"] = "High market volatility detected. Opportunistic wide-spread trading recommended."
    elif req.spread_pct > 0.03:
        condition = "SIDEWAYS"
        strategy = "LIQUIDITY"
        conf = 0.88
        reasons["market_state"] = f"Wide bid-ask spread ({round(req.spread_pct * 100, 2)}%). Market making liquidity strategy optimal."
    elif req.recent_trade_count > 20:
        condition = "BULLISH"
        strategy = "MOMENTUM"
        conf = 0.80
        reasons["market_state"] = "High trading volume with strong momentum. Momentum trend following recommended."
    else:
        condition = "SIDEWAYS"
        strategy = "CONTRARIAN"
        conf = 0.72
        reasons["market_state"] = "Quiet range-bound market. Mean reversion contrarian strategy recommended."

    return BotRecommendationResponse(
        market_condition=condition,
        recommended_strategy=strategy,
        recommendation_confidence=round(conf, 4),
        decision_reason=reasons,
        methodology="heuristic_market_regime_rules"
    )

if __name__ == "__main__":
    import uvicorn
    uvicorn.run("main:app", host="127.0.0.1", port=8001, reload=False)
