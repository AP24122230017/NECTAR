"""
Unit tests for NECTAR AI Service using FastAPI TestClient
"""

from fastapi.testclient import TestClient
from main import app

client = TestClient(app)

def test_health():
    response = client.get("/health")
    assert response.status_code == 200
    data = response.json()
    assert data["status"] == "UP"
    assert data["service"] == "NECTAR AI Service"

def test_market_intelligence_bullish():
    payload = {
        "symbol": "CHIX/INR",
        "current_price": 1050.0,
        "recent_prices": [1000.0, 1010.0, 1025.0, 1040.0, 1050.0],
        "horizon_seconds": 300
    }
    response = client.post("/api/ai/market-intelligence", json=payload)
    assert response.status_code == 200
    data = response.json()
    assert data["symbol"] == "CHIX/INR"
    assert data["direction"] == "BULLISH"
    assert data["predicted_price"] > 1050.0
    assert 0.5 <= data["confidence"] <= 1.0
    assert data["methodology"] == "heuristic_rolling_momentum_volatility"

def test_market_intelligence_bearish():
    payload = {
        "symbol": "CHIX/INR",
        "current_price": 950.0,
        "recent_prices": [1050.0, 1020.0, 990.0, 970.0, 950.0],
        "horizon_seconds": 300
    }
    response = client.post("/api/ai/market-intelligence", json=payload)
    assert response.status_code == 200
    data = response.json()
    assert data["direction"] == "BEARISH"
    assert data["predicted_price"] < 950.0

def test_fraud_detection_normal():
    payload = {
        "user_id": 1,
        "transaction_type": "P2P_TRANSFER",
        "amount": 10.0,
        "velocity_count_1h": 1,
        "total_amount_1h": 10.0
    }
    response = client.post("/api/ai/fraud-detection", json=payload)
    assert response.status_code == 200
    data = response.json()
    assert data["risk_level"] == "LOW"
    assert data["flagged"] is False
    assert data["methodology"] == "heuristic_threshold_rules"

def test_fraud_detection_critical():
    payload = {
        "user_id": 2,
        "transaction_type": "P2P_TRANSFER",
        "amount": 600.0,
        "velocity_count_1h": 18,
        "total_amount_1h": 1200.0
    }
    response = client.post("/api/ai/fraud-detection", json=payload)
    assert response.status_code == 200
    data = response.json()
    assert data["risk_level"] in ("HIGH", "CRITICAL")
    assert data["flagged"] is True
    assert len(data["detected_patterns"]) >= 2

def test_bot_recommendation():
    payload = {
        "current_price": 1000.0,
        "spread_pct": 0.04,
        "volatility_pct": 0.01,
        "recent_trade_count": 5
    }
    response = client.post("/api/ai/bot-recommendations", json=payload)
    assert response.status_code == 200
    data = response.json()
    assert data["recommended_strategy"] == "LIQUIDITY"
    assert data["methodology"] == "heuristic_market_regime_rules"

def test_market_intelligence_rejects_invalid_price_history():
    response = client.post("/api/ai/market-intelligence", json={
        "current_price": 1000.0,
        "recent_prices": [0.0, 1000.0]
    })
    assert response.status_code == 422

if __name__ == "__main__":
    test_health()
    test_market_intelligence_bullish()
    test_market_intelligence_bearish()
    test_fraud_detection_normal()
    test_fraud_detection_critical()
    test_bot_recommendation()
    print("ALL AI SERVICE TESTS PASSED SUCCESSFULLY!")
