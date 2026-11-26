/**
 * NECTAR 2.0 - Complete Exchange Client Application
 */

const app = {
  currentUser: null,
  activeView: 'dashboard',
  orderSide: 'BUY',
  orderType: 'LIMIT',
  preAuthToken: null,
  ecdsaKeyPair: null,
  pollTimer: null,
  chartHistory: [],

  async init() {
    this.setupNavigation();
    await this.checkAuth();
    await this.loadRecentTrades();
    this.startPolling();
    this.drawChart('priceChartCanvas');
  },

  // ------------------- Navigation & Views -------------------
  setupNavigation() {
    document.querySelectorAll('.nav-btn').forEach(btn => {
      btn.addEventListener('click', () => {
        const view = btn.dataset.view;
        this.showView(view);
      });
    });
  },

  showView(viewName) {
    this.activeView = viewName;
    document.querySelectorAll('.nav-btn').forEach(b => {
      b.classList.toggle('active', b.dataset.view === viewName);
    });
    document.querySelectorAll('.view-section').forEach(sec => {
      sec.classList.toggle('active', sec.id === `view-${viewName}`);
    });

    if (viewName === 'dashboard') {
      this.drawChart('priceChartCanvas');
      this.loadDashboard();
    } else if (viewName === 'trade') {
      this.drawChart('tradeChartCanvas');
      this.loadOrderBook();
      this.loadRecentTrades();
      this.loadUserOrders();
    } else if (viewName === 'wallet') {
      this.loadWallet();
      this.loadLedger();
    } else if (viewName === 'p2p') {
      this.loadP2pView();
    } else if (viewName === 'portfolio') {
      this.loadPortfolio();
    } else if (viewName === 'ai') {
      this.loadAiInsights();
    } else if (viewName === 'bots') {
      this.loadBotActivity();
    } else if (viewName === 'admin') {
      this.loadAdminDashboard();
    }
  },

  // ------------------- Auth -------------------
  async checkAuth() {
    try {
      const res = await fetch('/api/auth/me');
      if (res.ok) {
        const data = await res.json();
        if (data.success && data.user) {
          this.setLoggedIn(data.user);
          return;
        }
      }
    } catch (e) {
      console.warn('Auth check failed:', e);
    }
    this.setLoggedOut();
  },

  setLoggedIn(user) {
    this.currentUser = user;
    document.getElementById('unauth-controls').classList.add('hidden');
    document.getElementById('auth-controls').classList.remove('hidden');
    document.getElementById('user-display-name').textContent = user.username;
    document.getElementById('user-role-pill').textContent = user.role;

    if (user.role === 'ADMIN') {
      document.getElementById('admin-nav-btn').classList.remove('hidden');
    } else {
      document.getElementById('admin-nav-btn').classList.add('hidden');
    }

    this.loadWallet();
    this.checkSigningKey();
  },

  setLoggedOut() {
    this.currentUser = null;
    document.getElementById('unauth-controls').classList.remove('hidden');
    document.getElementById('auth-controls').classList.add('hidden');
    document.getElementById('admin-nav-btn').classList.add('hidden');
  },

  showAuthModal(mode) {
    document.getElementById('auth-modal').classList.remove('hidden');
    this.switchAuthMode(mode);
  },

  closeAuthModal() {
    document.getElementById('auth-modal').classList.add('hidden');
  },

  switchAuthMode(mode) {
    const isLogin = mode === 'login';
    document.getElementById('auth-modal-title').textContent = isLogin ? 'Sign In to NECTAR' : 'Create Student Account';
    document.getElementById('login-form').classList.toggle('hidden', !isLogin);
    document.getElementById('register-form').classList.toggle('hidden', isLogin);
    document.getElementById('twofa-form').classList.add('hidden');
  },

  async handleLogin(event) {
    event.preventDefault();
    const identifier = document.getElementById('login-identifier').value.trim();
    const password = document.getElementById('login-password').value;

    try {
      const res = await fetch('/api/auth/login', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ identifier, password })
      });
      const data = await res.json();

      if (!res.ok || !data.success) {
        this.showToast(data.message || 'Login failed', 'error');
        return;
      }

      if (data.requires2FA) {
        this.preAuthToken = data.preAuthToken;
        document.getElementById('login-form').classList.add('hidden');
        document.getElementById('twofa-form').classList.remove('hidden');
        document.getElementById('auth-modal-title').textContent = '2FA Challenge';
        this.showToast('Please enter your 6-digit TOTP code', 'info');
        return;
      }

      this.setLoggedIn(data.user);
      this.closeAuthModal();
      this.showToast('Logged in successfully! Welcome to NECTAR.', 'success');
      this.showView('dashboard');
    } catch (e) {
      this.showToast('Network error during login', 'error');
    }
  },

  async handle2FaSubmit(event) {
    event.preventDefault();
    const code = document.getElementById('twofa-code').value.trim();

    try {
      const res = await fetch('/api/auth/verify-2fa', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ preAuthToken: this.preAuthToken, code })
      });
      const data = await res.json();

      if (!res.ok || !data.success) {
        this.showToast(data.message || '2FA verification failed', 'error');
        return;
      }

      this.setLoggedIn(data.user);
      this.closeAuthModal();
      this.showToast('2FA verification successful!', 'success');
      this.showView('dashboard');
    } catch (e) {
      this.showToast('Network error during 2FA verification', 'error');
    }
  },

  async handleRegister(event) {
    event.preventDefault();
    const username = document.getElementById('reg-username').value.trim();
    const email = document.getElementById('reg-email').value.trim();
    const password = document.getElementById('reg-password').value;

    try {
      const res = await fetch('/api/auth/register', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ username, email, password })
      });
      const data = await res.json();

      if (!res.ok || !data.success) {
        this.showToast(data.message || 'Registration failed', 'error');
        return;
      }

      this.setLoggedIn(data.user);
      this.closeAuthModal();
      this.showToast('Registration successful! ₹50,000 virtual grant added to your wallet.', 'success');
      this.showView('dashboard');
    } catch (e) {
      this.showToast('Network error during registration', 'error');
    }
  },

  async logout() {
    try {
      await fetch('/api/auth/logout', { method: 'POST' });
    } catch (e) {}
    this.setLoggedOut();
    this.showToast('Logged out successfully.', 'info');
    this.showView('dashboard');
  },

  // ------------------- Live Polling & Data -------------------
  startPolling() {
    if (this.pollTimer) clearInterval(this.pollTimer);
    this.pollTimer = setInterval(() => {
      this.loadTicker();
      if (this.activeView === 'trade') {
        this.loadOrderBook();
        this.loadRecentTrades();
        if (this.currentUser) this.loadUserOrders();
      } else if (this.activeView === 'dashboard') {
        this.loadRecentTrades();
      }
    }, 3000);
  },

  async loadTicker() {
    try {
      const res = await fetch('/api/market/ticker');
      if (!res.ok) return;
      const data = await res.json();
      if (data.success && data.ticker) {
        const t = data.ticker;
        const last = parseFloat(t.lastPrice).toFixed(2);
        document.getElementById('dash-last-price').textContent = `₹${last}`;
        document.getElementById('dash-high-low').textContent = `₹${parseFloat(t.high24h).toFixed(2)} / ₹${parseFloat(t.low24h).toFixed(2)}`;
        document.getElementById('dash-volume').textContent = `${parseFloat(t.volume24h).toFixed(4)} CHIX`;
        document.getElementById('trade-ticker-price').textContent = `₹${last}`;

      }
    } catch (e) {}
  },

  async loadDashboard() {
    await this.loadTicker();
    if (this.currentUser) {
      await this.loadWallet();
    }
  },

  async loadWallet() {
    if (!this.currentUser) return;
    try {
      const res = await fetch('/api/wallet');
      if (!res.ok) return;
      const data = await res.json();
      if (data.success && data.wallet) {
        const w = data.wallet;
        const availInr = parseFloat(w.availableINR).toLocaleString('en-IN', { minimumFractionDigits: 2 });
        const resInr = parseFloat(w.reservedINR).toLocaleString('en-IN', { minimumFractionDigits: 2 });
        const availChix = parseFloat(w.availableCHIX).toFixed(8);
        const resChix = parseFloat(w.reservedCHIX).toFixed(8);

        document.getElementById('dash-avail-inr').textContent = `₹${availInr}`;
        document.getElementById('dash-res-inr').textContent = `₹${resInr}`;
        document.getElementById('dash-avail-chix').textContent = `${availChix} CHIX`;
        document.getElementById('dash-res-chix').textContent = resChix;

        document.getElementById('wallet-avail-inr').textContent = `₹${availInr}`;
        document.getElementById('wallet-res-inr').textContent = `₹${resInr}`;
        document.getElementById('wallet-avail-chix').textContent = availChix;
        document.getElementById('wallet-res-chix').textContent = resChix;

        this.updateOrderBalanceDisplay();
      }
    } catch (e) {}
  },

  async loadLedger() {
    if (!this.currentUser) return;
    try {
      const res = await fetch('/api/wallet/ledger');
      if (!res.ok) return;
      const data = await res.json();
      const tbody = document.getElementById('ledger-entries-body');
      tbody.innerHTML = '';

      if (!data.entries || data.entries.length === 0) {
        tbody.innerHTML = '<tr><td colspan="8" style="text-align: center; color: var(--text-muted);">No ledger entries yet</td></tr>';
        return;
      }

      data.entries.forEach(e => {
        const row = document.createElement('tr');
        const dirBadge = e.direction === 'CREDIT' ? '<span class="badge badge-green">CREDIT</span>' : '<span class="badge badge-red">DEBIT</span>';
        row.innerHTML = `
          <td>#${e.id}</td>
          <td style="font-family: monospace; font-size: 0.75rem;">${e.transactionGroupId.substring(0, 8)}...</td>
          <td>${e.accountType}</td>
          <td><strong>${e.assetCode}</strong></td>
          <td>${dirBadge}</td>
          <td style="font-weight: 600;">${parseFloat(e.amount).toFixed(e.assetCode === 'INR' ? 2 : 4)}</td>
          <td>${e.referenceType} (${e.referenceId})</td>
          <td style="color: var(--text-muted); font-size: 0.78rem;">${new Date(e.createdAt).toLocaleTimeString()}</td>
        `;
        tbody.appendChild(row);
      });
    } catch (e) {}
  },

  async verifyReconciliation() {
    if (!this.currentUser) return;
    try {
      const res = await fetch('/api/wallet/reconcile');
      const data = await res.json();
      const report = document.getElementById('reconciliation-report');
      report.classList.remove('hidden');

      if (data.success && data.isBalanced) {
        report.style.background = 'rgba(14, 203, 129, 0.15)';
        report.style.borderColor = 'var(--buy-green)';
        report.innerHTML = `
          <strong>✓ Double-Entry Reconciliation Verified:</strong><br>
          Wallet INR: ₹${data.walletINRTotal} == Ledger Net INR: ₹${data.ledgerINRTotal}<br>
          Wallet CHIX: ${data.walletCHIXTotal} == Ledger Net CHIX: ${data.ledgerCHIXTotal}
        `;
        this.showToast('Reconciliation check passed! All funds account for 100% of ledger entries.', 'success');
      } else {
        report.style.background = 'rgba(246, 70, 93, 0.15)';
        report.style.borderColor = 'var(--sell-red)';
        report.innerHTML = `<strong>⚠️ Reconciliation Mismatch Detected!</strong> Check discrepancy reports.`;
        this.showToast('Reconciliation mismatch!', 'error');
      }
    } catch (e) {
      this.showToast('Failed to run reconciliation check', 'error');
    }
  },

  // ------------------- Trading -------------------
  setOrderSide(side) {
    this.orderSide = side;
    const isBuy = side === 'BUY';
    document.getElementById('tab-buy').className = isBuy ? 'btn btn-buy' : 'btn btn-secondary';
    document.getElementById('tab-sell').className = !isBuy ? 'btn btn-sell' : 'btn btn-secondary';

    const submitBtn = document.getElementById('order-submit-btn');
    submitBtn.className = isBuy ? 'btn btn-buy' : 'btn btn-sell';
    submitBtn.textContent = `Place ${side} Order`;

    this.updateOrderBalanceDisplay();
    this.calculateOrderTotal();
  },

  setOrderType(type) {
    this.orderType = type;
    const isLimit = type === 'LIMIT';
    document.getElementById('type-limit').classList.toggle('active', isLimit);
    document.getElementById('type-market').classList.toggle('active', !isLimit);
    document.getElementById('limit-price-group').style.display = isLimit ? 'block' : 'none';
    this.calculateOrderTotal();
  },

  updateOrderBalanceDisplay() {
    const isBuy = this.orderSide === 'BUY';
    const availElem = document.getElementById('order-avail-balance');
    if (isBuy) {
      const inrText = document.getElementById('dash-avail-inr').textContent || '₹50,000.00';
      availElem.textContent = inrText;
    } else {
      const chixText = document.getElementById('dash-avail-chix').textContent || '0.0000 CHIX';
      availElem.textContent = chixText;
    }
  },

  calculateOrderTotal() {
    const qty = parseFloat(document.getElementById('order-qty').value) || 0;
    let price = parseFloat(document.getElementById('order-price').value) || 0;

    if (this.orderType === 'MARKET') {
      const tickerText = document.getElementById('trade-ticker-price').textContent.replace('₹', '').replace(',', '');
      price = parseFloat(tickerText) || 1000;
    }

    const total = qty * price;
    document.getElementById('order-est-total').textContent = `₹${total.toLocaleString('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`;
  },

  quickFill(pct) {
    const isBuy = this.orderSide === 'BUY';
    let price = parseFloat(document.getElementById('order-price').value) || 0;
    if (this.orderType === 'MARKET') {
      const tickerText = document.getElementById('trade-ticker-price').textContent.replace('₹', '').replace(',', '');
      price = parseFloat(tickerText) || 1000;
    }

    if (isBuy) {
      const inrRaw = document.getElementById('dash-avail-inr').textContent.replace('₹', '').replace(/,/g, '');
      const availInr = parseFloat(inrRaw) || 0;
      if (price > 0) {
        const qty = ((availInr * pct) / price).toFixed(4);
        document.getElementById('order-qty').value = qty;
      }
    } else {
      const chixRaw = document.getElementById('dash-avail-chix').textContent.replace(' CHIX', '').replace(/,/g, '');
      const availChix = parseFloat(chixRaw) || 0;
      document.getElementById('order-qty').value = (availChix * pct).toFixed(4);
    }
    this.calculateOrderTotal();
  },

  async submitOrder(event) {
    event.preventDefault();
    if (!this.currentUser) {
      this.showAuthModal('login');
      return;
    }

    const quantity = document.getElementById('order-qty').value.trim();
    const priceInput = document.getElementById('order-price').value.trim();

    const payload = {
      side: this.orderSide,
      type: this.orderType,
      quantity: quantity
    };

    if (this.orderType === 'LIMIT') {
      payload.price = priceInput;
    }

    try {
      const res = await fetch('/api/orders', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(payload)
      });
      const data = await res.json();

      if (!res.ok || !data.success) {
        this.showToast(data.message || 'Order execution failed', 'error');
        return;
      }

      this.showToast(`Order placed successfully: ${data.order.status}`, 'success');
      document.getElementById('order-qty').value = '';
      this.loadWallet();
      this.loadOrderBook();
      this.loadUserOrders();
      this.loadRecentTrades();
    } catch (e) {
      this.showToast('Network error while placing order', 'error');
    }
  },

  async cancelOrder(orderId) {
    if (!confirm('Are you sure you want to cancel this order? Unfilled reservation will be released.')) return;
    try {
      const res = await fetch(`/api/orders/${orderId}`, { method: 'DELETE' });
      const data = await res.json();

      if (!res.ok || !data.success) {
        this.showToast(data.message || 'Order cancellation failed', 'error');
        return;
      }

      this.showToast('Order cancelled successfully', 'info');
      this.loadWallet();
      this.loadUserOrders();
      this.loadOrderBook();
    } catch (e) {
      this.showToast('Failed to cancel order', 'error');
    }
  },

  async loadOrderBook() {
    try {
      const res = await fetch('/api/market/order-book');
      if (!res.ok) return;
      const data = await res.json();
      if (!data.success || !data.orderBook) return;

      const { bids, asks } = data.orderBook;
      const asksTbody = document.getElementById('order-book-asks');
      const bidsTbody = document.getElementById('order-book-bids');

      asksTbody.innerHTML = '';
      bidsTbody.innerHTML = '';

      if (asks.length === 0) {
        asksTbody.innerHTML = '<tr><td colspan="3" style="text-align: center; color: var(--text-muted);">No asks on book</td></tr>';
      } else {
        // Show asks ordered highest at top down to lowest
        const displayAsks = [...asks].reverse().slice(0, 7);
        displayAsks.forEach(a => {
          const row = document.createElement('tr');
          row.className = 'ask-row';
          const total = (parseFloat(a.price) * parseFloat(a.quantity)).toFixed(2);
          row.innerHTML = `<td>₹${parseFloat(a.price).toFixed(2)}</td><td>${parseFloat(a.quantity).toFixed(4)}</td><td>₹${total}</td>`;
          asksTbody.appendChild(row);
        });
      }

      // Mid Spread
      if (bids.length > 0 && asks.length > 0) {
        const bestBid = parseFloat(bids[0].price);
        const bestAsk = parseFloat(asks[0].price);
        const spread = bestAsk - bestBid;
        const spreadPct = ((spread / bestBid) * 100).toFixed(2);
        document.getElementById('order-book-spread').textContent = `Spread: ₹${spread.toFixed(2)} (${spreadPct}%)`;
      } else {
        document.getElementById('order-book-spread').textContent = 'Spread: N/A';
      }

      if (bids.length === 0) {
        bidsTbody.innerHTML = '<tr><td colspan="3" style="text-align: center; color: var(--text-muted);">No bids on book</td></tr>';
      } else {
        bids.slice(0, 7).forEach(b => {
          const row = document.createElement('tr');
          row.className = 'bid-row';
          const total = (parseFloat(b.price) * parseFloat(b.quantity)).toFixed(2);
          row.innerHTML = `<td>₹${parseFloat(b.price).toFixed(2)}</td><td>${parseFloat(b.quantity).toFixed(4)}</td><td>₹${total}</td>`;
          bidsTbody.appendChild(row);
        });
      }
    } catch (e) {}
  },

  async loadUserOrders() {
    if (!this.currentUser) return;
    try {
      const res = await fetch('/api/orders/open');
      if (!res.ok) return;
      const data = await res.json();
      const tbody = document.getElementById('user-open-orders-body');
      tbody.innerHTML = '';

      if (!data.orders || data.orders.length === 0) {
        tbody.innerHTML = '<tr><td colspan="6" style="text-align: center; color: var(--text-muted);">No open orders</td></tr>';
        return;
      }

      data.orders.forEach(o => {
        const row = document.createElement('tr');
        const sideBadge = o.side === 'BUY' ? '<span class="badge badge-green">BUY</span>' : '<span class="badge badge-red">SELL</span>';
        row.innerHTML = `
          <td>${new Date(o.createdAt).toLocaleTimeString()}</td>
          <td>${sideBadge}</td>
          <td>${o.type}</td>
          <td>₹${parseFloat(o.limitPrice || 0).toFixed(2)}</td>
          <td>${parseFloat(o.remainingQuantity).toFixed(4)}</td>
          <td><button class="btn btn-danger" style="padding: 0.2rem 0.5rem; font-size: 0.72rem;" onclick="app.cancelOrder(${o.id})">Cancel</button></td>
        `;
        tbody.appendChild(row);
      });
    } catch (e) {}
  },

  async loadRecentTrades() {
    try {
      const res = await fetch('/api/market/trades');
      if (!res.ok) return;
      const data = await res.json();
      const tbody = document.getElementById('recent-trades-body');
      this.chartHistory = (data.trades || [])
        .map(t => Number(t.executionPrice))
        .filter(Number.isFinite)
        .reverse()
        .slice(-25);
      this.drawChart(this.activeView === 'trade' ? 'tradeChartCanvas' : 'priceChartCanvas');
      if (!tbody) return;
      tbody.innerHTML = '';

      if (!data.trades || data.trades.length === 0) {
        tbody.innerHTML = '<tr><td colspan="3" style="text-align: center; color: var(--text-muted);">No recent trades</td></tr>';
        return;
      }

      data.trades.slice(0, 10).forEach(t => {
        const row = document.createElement('tr');
        row.innerHTML = `
          <td style="color: var(--buy-green); font-weight: 600;">₹${parseFloat(t.executionPrice).toFixed(2)}</td>
          <td>${parseFloat(t.quantity).toFixed(4)}</td>
          <td style="color: var(--text-muted);">${new Date(t.executedAt).toLocaleTimeString()}</td>
        `;
        tbody.appendChild(row);
      });
    } catch (e) {}
  },

  // ------------------- P2P Transfers & ECDSA -------------------
  async checkSigningKey() {
    if (!this.currentUser) return;
    try {
      const res = await fetch('/api/security/keys');
      if (!res.ok) return;
      const data = await res.json();
      const statusText = document.getElementById('key-status-text');
      if (data.success && data.hasKey) {
        statusText.textContent = `Active (${data.key.keyId})`;
        statusText.style.color = 'var(--buy-green)';
      } else {
        statusText.textContent = 'None registered (Click to generate)';
        statusText.style.color = 'var(--sell-red)';
      }
    } catch (e) {}
  },

  async setupEcdsaKey() {
    if (!this.currentUser) return;
    try {
      // Generate Web Crypto ECDSA P-256 Key
      const keyPair = await window.crypto.subtle.generateKey(
        { name: 'ECDSA', namedCurve: 'P-256' },
        true, // extractable
        ['sign', 'verify']
      );

      this.ecdsaKeyPair = keyPair;

      // Export SPKI public key
      const exportedSpki = await window.crypto.subtle.exportKey('spki', keyPair.publicKey);
      const base64PublicKey = btoa(String.fromCharCode(...new Uint8Array(exportedSpki)));
      const keyId = `key_${this.currentUser.username}_${Date.now()}`;

      // Register with backend
      const res = await fetch('/api/security/keys', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ keyId, publicKey: base64PublicKey })
      });
      const data = await res.json();

      if (res.ok && data.success) {
        this.showToast('ECDSA P-256 key pair generated and registered successfully!', 'success');
        this.checkSigningKey();
      } else {
        this.showToast(data.message || 'Key registration failed', 'error');
      }
    } catch (e) {
      this.showToast('Failed to generate ECDSA key: ' + e.message, 'error');
    }
  },

  async submitP2pTransfer(event) {
    event.preventDefault();
    if (!this.currentUser) {
      this.showAuthModal('login');
      return;
    }

    if (!this.ecdsaKeyPair) {
      await this.setupEcdsaKey();
      if (!this.ecdsaKeyPair) {
        this.showToast('Signing key must be generated first', 'error');
        return;
      }
    }

    const recipient = document.getElementById('p2p-recipient').value.trim();
    const amount = parseFloat(document.getElementById('p2p-amount').value).toFixed(8);
    const nonce = `nonce_${Date.now()}_${Math.random().toString(36).substring(2, 9)}`;
    const idempotencyKey = `idemp_${Date.now()}_${Math.random().toString(36).substring(2, 9)}`;
    const expiresAt = new Date(Date.now() + 3600 * 1000).toISOString();

    try {
      const resolveResponse = await fetch('/api/transfers/resolve', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ recipient })
      });
      const resolveData = await resolveResponse.json();
      if (!resolveResponse.ok || !resolveData.success || !resolveData.recipient) {
        this.showToast(resolveData.message || 'Could not resolve recipient', 'error');
        return;
      }

      const canonicalText = `1.0|NECTAR_P2P|TRANSFER|${this.currentUser.id}|${resolveData.recipient.id}|CHIX|${amount}|${nonce}|${expiresAt}`;
      const encoder = new TextEncoder();
      const dataToSign = encoder.encode(canonicalText);

      const signatureBytes = await window.crypto.subtle.sign(
        { name: 'ECDSA', hash: { name: 'SHA-256' } },
        this.ecdsaKeyPair.privateKey,
        dataToSign
      );

      const base64Sig = btoa(String.fromCharCode(...new Uint8Array(signatureBytes)));

      const res = await fetch('/api/transfers', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          recipient,
          amount,
          nonce,
          signature: base64Sig,
          idempotencyKey,
          expiresAt
        })
      });
      const data = await res.json();

      if (!res.ok || !data.success) {
        this.showToast(data.message || 'P2P transfer failed', 'error');
        return;
      }

      this.showToast(`Sent ${amount} CHIX to ${recipient} successfully!`, 'success');
      document.getElementById('p2p-amount').value = '';
      this.loadWallet();
      this.loadTransfers();
    } catch (e) {
      this.showToast('Transfer failed: ' + e.message, 'error');
    }
  },

  async loadP2pView() {
    this.checkSigningKey();
    this.loadTransfers();
  },

  async loadTransfers() {
    if (!this.currentUser) return;
    try {
      const res = await fetch('/api/transfers');
      if (!res.ok) return;
      const data = await res.json();
      const tbody = document.getElementById('transfers-history-body');
      tbody.innerHTML = '';

      if (!data.transfers || data.transfers.length === 0) {
        tbody.innerHTML = '<tr><td colspan="6" style="text-align: center; color: var(--text-muted);">No transfers yet</td></tr>';
        return;
      }

      data.transfers.forEach(t => {
        const isSent = t.senderUserId === this.currentUser.id;
        const dirBadge = isSent ? '<span class="badge badge-red">SENT</span>' : '<span class="badge badge-green">RECEIVED</span>';
        const party = isSent ? t.recipientUsername : t.senderUsername;
        const row = document.createElement('tr');
        row.innerHTML = `
          <td>${dirBadge}</td>
          <td><strong>${party}</strong></td>
          <td style="font-weight: 600;">${parseFloat(t.amount).toFixed(4)} CHIX</td>
          <td><span class="badge badge-green">${t.status}</span></td>
          <td style="font-family: monospace; font-size: 0.72rem;">${t.nonce.substring(0, 10)}...</td>
          <td style="color: var(--text-muted); font-size: 0.78rem;">${new Date(t.createdAt).toLocaleTimeString()}</td>
        `;
        tbody.appendChild(row);
      });
    } catch (e) {}
  },

  // ------------------- Portfolio -------------------
  async loadPortfolio() {
    if (!this.currentUser) return;
    try {
      const res = await fetch('/api/portfolio');
      if (!res.ok) return;
      const data = await res.json();
      if (!data.success || !data.portfolio) return;

      const p = data.portfolio;
      const totVal = parseFloat(p.totalPortfolioValueINR).toLocaleString('en-IN', { minimumFractionDigits: 2 });
      const inrVal = parseFloat(p.totalINR).toLocaleString('en-IN', { minimumFractionDigits: 2 });
      const chixVal = parseFloat(p.chixValueINR).toLocaleString('en-IN', { minimumFractionDigits: 2 });

      document.getElementById('dash-net-worth').textContent = `₹${totVal}`;
      document.getElementById('port-total-val').textContent = `₹${totVal}`;
      document.getElementById('port-inr-val').textContent = `₹${inrVal}`;
      document.getElementById('port-chix-val').textContent = `₹${chixVal}`;

      document.getElementById('p-avail-inr').textContent = `₹${parseFloat(p.availableINR).toLocaleString('en-IN', { minimumFractionDigits: 2 })}`;
      document.getElementById('p-res-inr').textContent = `₹${parseFloat(p.reservedINR).toLocaleString('en-IN', { minimumFractionDigits: 2 })}`;
      document.getElementById('p-tot-inr').textContent = `₹${inrVal}`;

      document.getElementById('p-avail-chix').textContent = parseFloat(p.availableCHIX).toFixed(8);
      document.getElementById('p-res-chix').textContent = parseFloat(p.reservedCHIX).toFixed(8);
      document.getElementById('p-tot-chix').textContent = parseFloat(p.totalCHIX).toFixed(8);
      document.getElementById('p-chix-price').textContent = `₹${parseFloat(p.chixPriceINR).toFixed(2)}`;
      document.getElementById('p-val-chix').textContent = `₹${chixVal}`;
    } catch (e) {}
  },

  // ------------------- AI Insights -------------------
  async loadAiInsights() {
    try {
      const res = await fetch('/api/ai/market-intelligence');
      if (res.ok) {
        const data = await res.json();
        if (data.success && data.intelligence) {
          const intel = data.intelligence;
          const dirElem = document.getElementById('ai-trend-direction');
          dirElem.textContent = intel.direction;
          dirElem.className = intel.direction === 'BULLISH' ? 'stat-value up' : (intel.direction === 'BEARISH' ? 'stat-value down' : 'stat-value');
          document.getElementById('ai-confidence').textContent = `${(parseFloat(intel.confidence) * 100).toFixed(1)}%`;
          document.getElementById('ai-target-price').textContent = `₹${parseFloat(intel.predictedPrice).toFixed(2)}`;
        }
      }

      const recRes = await fetch('/api/ai/bot-recommendations');
      if (recRes.ok) {
        const recData = await recRes.json();
        if (recData.success && recData.recommendation) {
          document.getElementById('ai-bot-strategy').textContent = recData.recommendation.recommendedStrategy;
        }
      }

      const predRes = await fetch('/api/ai/predictions');
      if (predRes.ok) {
        const predData = await predRes.json();
        const tbody = document.getElementById('ai-predictions-body');
        tbody.innerHTML = '';
        if (predData.predictions && predData.predictions.length > 0) {
          predData.predictions.slice(0, 7).forEach(p => {
            const row = document.createElement('tr');
            row.innerHTML = `
              <td><strong>${p.symbol}</strong></td>
              <td><span class="badge ${p.direction === 'BULLISH' ? 'badge-green' : 'badge-red'}">${p.direction}</span></td>
              <td>${(parseFloat(p.confidence) * 100).toFixed(1)}%</td>
              <td>₹${parseFloat(p.referencePrice).toFixed(2)}</td>
              <td style="color: var(--text-muted); font-size: 0.78rem;">${new Date(p.targetTime).toLocaleTimeString()}</td>
            `;
            tbody.appendChild(row);
          });
        } else {
          tbody.innerHTML = '<tr><td colspan="5" style="text-align: center; color: var(--text-muted);">No predictions yet</td></tr>';
        }
      }

      const fraudRes = await fetch('/api/ai/fraud-assessments');
      if (fraudRes.ok) {
        const fraudData = await fraudRes.json();
        const tbody = document.getElementById('ai-fraud-body');
        tbody.innerHTML = '';
        if (fraudData.assessments && fraudData.assessments.length > 0) {
          fraudData.assessments.slice(0, 7).forEach(f => {
            const row = document.createElement('tr');
            const lvlBadge = f.riskLevel === 'CRITICAL' || f.riskLevel === 'HIGH' ? 'badge-red' : (f.riskLevel === 'MEDIUM' ? 'badge-gold' : 'badge-green');
            row.innerHTML = `
              <td>${f.transactionType}</td>
              <td style="font-weight: 600;">${(parseFloat(f.riskScore) * 100).toFixed(1)}%</td>
              <td><span class="badge ${lvlBadge}">${f.riskLevel}</span></td>
              <td style="font-size: 0.75rem;">${f.detectedPatterns || 'None'}</td>
              <td style="color: var(--text-muted); font-size: 0.78rem;">${new Date(f.assessedAt).toLocaleTimeString()}</td>
            `;
            tbody.appendChild(row);
          });
        } else {
          tbody.innerHTML = '<tr><td colspan="5" style="text-align: center; color: var(--text-muted);">No suspicious activities detected</td></tr>';
        }
      }
    } catch (e) {}
  },

  // ------------------- Bot Activity -------------------
  async loadBotActivity() {
    try {
      const res = await fetch('/api/admin/bot-activity');
      if (!res.ok) return;
      const data = await res.json();
      const tbody = document.getElementById('bot-activity-body');
      tbody.innerHTML = '';

      if (!data.activity || data.activity.length === 0) {
        tbody.innerHTML = '<tr><td colspan="4" style="text-align: center; color: var(--text-muted);">No bot activity logged yet</td></tr>';
        return;
      }

      data.activity.slice(0, 15).forEach(a => {
        let reason = a.decisionMetadata;
        try {
          const parsed = JSON.parse(a.decisionMetadata);
          if (parsed.reason) reason = parsed.reason;
        } catch (ignored) {}

        const row = document.createElement('tr');
        row.innerHTML = `
          <td><span class="badge badge-gold">${a.strategy}</span></td>
          <td>${a.orderId ? `#${a.orderId}` : '—'}</td>
          <td style="font-size: 0.82rem;">${reason}</td>
          <td style="color: var(--text-muted); font-size: 0.78rem;">${new Date(a.createdAt).toLocaleTimeString()}</td>
        `;
        tbody.appendChild(row);
      });
    } catch (e) {}
  },

  // ------------------- Admin Dashboard -------------------
  async loadAdminDashboard() {
    if (!this.currentUser || this.currentUser.role !== 'ADMIN') return;
    this.loadAdminUsers();
    this.loadAdminSecurityEvents();
  },

  async loadAdminUsers() {
    try {
      const res = await fetch('/api/admin/users');
      if (!res.ok) return;
      const data = await res.json();
      const tbody = document.getElementById('admin-users-body');
      tbody.innerHTML = '';

      data.users.forEach(u => {
        const row = document.createElement('tr');
        const statusBadge = u.status === 'ACTIVE' ? '<span class="badge badge-green">ACTIVE</span>' : '<span class="badge badge-red">' + u.status + '</span>';
        const toggleBtnText = u.status === 'ACTIVE' ? 'Suspend' : 'Reactivate';
        const nextStatus = u.status === 'ACTIVE' ? 'SUSPENDED' : 'ACTIVE';

        row.innerHTML = `
          <td>#${u.id}</td>
          <td><strong>${u.username}</strong></td>
          <td>${u.email}</td>
          <td><span class="badge ${u.role === 'ADMIN' ? 'badge-gold' : 'badge-blue'}">${u.role}</span></td>
          <td>${statusBadge}</td>
          <td>₹${parseFloat(u.availableINR).toLocaleString('en-IN', { minimumFractionDigits: 2 })}</td>
          <td>${parseFloat(u.availableCHIX).toFixed(4)}</td>
          <td><button class="btn btn-secondary" style="padding: 0.2rem 0.5rem; font-size: 0.72rem;" onclick="app.updateUserStatus(${u.id}, '${nextStatus}')">${toggleBtnText}</button></td>
        `;
        tbody.appendChild(row);
      });
    } catch (e) {}
  },

  async updateUserStatus(userId, status) {
    if (!confirm(`Change user #${userId} status to ${status}?`)) return;
    try {
      const res = await fetch(`/api/admin/users/${userId}/status`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ status, reason: 'Administrator toggle' })
      });
      const data = await res.json();
      if (res.ok && data.success) {
        this.showToast(`User status updated to ${status}`, 'success');
        this.loadAdminUsers();
      } else {
        this.showToast(data.message || 'Failed to update user', 'error');
      }
    } catch (e) {
      this.showToast('Network error while updating user', 'error');
    }
  },

  async loadAdminSecurityEvents() {
    try {
      const res = await fetch('/api/admin/security-events');
      if (!res.ok) return;
      const data = await res.json();
      const tbody = document.getElementById('admin-security-events-body');
      tbody.innerHTML = '';

      if (!data.events || data.events.length === 0) {
        tbody.innerHTML = '<tr><td colspan="7" style="text-align: center; color: var(--text-muted);">No security events recorded</td></tr>';
        return;
      }

      data.events.slice(0, 15).forEach(e => {
        const sevBadge = e.severity === 'CRITICAL' ? 'badge-red' : (e.severity === 'WARNING' ? 'badge-gold' : 'badge-blue');
        const row = document.createElement('tr');
        row.innerHTML = `
          <td>#${e.id}</td>
          <td><strong>${e.eventType}</strong></td>
          <td><span class="badge ${sevBadge}">${e.severity}</span></td>
          <td>${e.userId || '—'}</td>
          <td>${e.ipAddress}</td>
          <td style="font-family: monospace; font-size: 0.72rem;">${e.correlationId.substring(0, 8)}...</td>
          <td style="color: var(--text-muted); font-size: 0.78rem;">${new Date(e.createdAt).toLocaleTimeString()}</td>
        `;
        tbody.appendChild(row);
      });
    } catch (e) {}
  },

  async verifyAuditChain() {
    try {
      const res = await fetch('/api/admin/audit/verify', { method: 'POST' });
      const data = await res.json();
      const box = document.getElementById('audit-verify-result');

      if (res.ok && data.success && data.isValid) {
        box.style.background = 'rgba(14, 203, 129, 0.15)';
        box.style.border = '1px solid var(--buy-green)';
        box.innerHTML = `
          <strong style="color: var(--buy-green);">✓ Cryptographic Chain Validated:</strong><br>
          Mathematically verified ${data.verifiedRecordsCount} audit records.<br>
          Every record has a matching SHA-256 current hash linked to its predecessor.<br>
          Zero hash tampering or sequence gaps detected.
        `;
        this.showToast('Audit chain verified successfully!', 'success');
      } else {
        box.style.background = 'rgba(246, 70, 93, 0.15)';
        box.style.border = '1px solid var(--sell-red)';
        box.innerHTML = `
          <strong style="color: var(--sell-red);">⚠️ Audit Chain Broken or Tampered:</strong><br>
          ${data.message || 'Integrity failure detected.'}
        `;
        this.showToast('Audit chain verification failed!', 'error');
      }
    } catch (e) {
      this.showToast('Failed to execute audit verification', 'error');
    }
  },

  // ------------------- Price Chart (Canvas) -------------------
  drawChart(canvasId) {
    const canvas = document.getElementById(canvasId);
    if (!canvas) return;
    const ctx = canvas.getContext('2d');
    const width = canvas.width;
    const height = canvas.height;

    ctx.clearRect(0, 0, width, height);

    // Draw background grid lines
    ctx.strokeStyle = '#1e2638';
    ctx.lineWidth = 1;
    for (let y = 30; y < height; y += 40) {
      ctx.beginPath();
      ctx.moveTo(0, y);
      ctx.lineTo(width, y);
      ctx.stroke();
    }

    const data = this.chartHistory;
    if (data.length === 0) {
      ctx.fillStyle = '#848e9c';
      ctx.font = '14px sans-serif';
      ctx.textAlign = 'center';
      ctx.fillText('No recorded trades yet', width / 2, height / 2);
      return;
    }
    if (data.length === 1) {
      ctx.fillStyle = '#0ecb81';
      ctx.beginPath();
      ctx.arc(width / 2, height / 2, 4, 0, Math.PI * 2);
      ctx.fill();
      return;
    }

    const min = Math.min(...data) * 0.995;
    const max = Math.max(...data) * 1.005;
    const range = max - min || 1;

    const stepX = width / (data.length - 1);

    // Create gradient fill
    const grad = ctx.createLinearGradient(0, 0, 0, height);
    grad.addColorStop(0, 'rgba(14, 203, 129, 0.35)');
    grad.addColorStop(1, 'rgba(14, 203, 129, 0.0)');

    ctx.beginPath();
    ctx.moveTo(0, height);
    for (let i = 0; i < data.length; i++) {
      const x = i * stepX;
      const y = height - ((data[i] - min) / range) * (height - 40) - 20;
      ctx.lineTo(x, y);
    }
    ctx.lineTo(width, height);
    ctx.closePath();
    ctx.fillStyle = grad;
    ctx.fill();

    // Line stroke
    ctx.beginPath();
    for (let i = 0; i < data.length; i++) {
      const x = i * stepX;
      const y = height - ((data[i] - min) / range) * (height - 40) - 20;
      if (i === 0) ctx.moveTo(x, y);
      else ctx.lineTo(x, y);
    }
    ctx.strokeStyle = '#0ecb81';
    ctx.lineWidth = 2.5;
    ctx.stroke();

    // Draw latest price tag
    const lastPrice = data[data.length - 1];
    const lastY = height - ((lastPrice - min) / range) * (height - 40) - 20;
    ctx.fillStyle = '#0ecb81';
    ctx.beginPath();
    ctx.arc(width - 5, lastY, 4, 0, Math.PI * 2);
    ctx.fill();

    ctx.fillStyle = '#fff';
    ctx.font = 'bold 12px sans-serif';
    ctx.fillText(`₹${lastPrice.toFixed(2)}`, width - 75, Math.max(lastY - 8, 20));
  },

  // ------------------- Toast UI -------------------
  showToast(message, type = 'info') {
    const container = document.getElementById('toast-container');
    const toast = document.createElement('div');
    toast.className = `toast ${type}`;
    toast.textContent = message;
    container.appendChild(toast);

    setTimeout(() => {
      toast.style.opacity = '0';
      toast.style.transition = 'opacity 0.5s ease';
      setTimeout(() => toast.remove(), 500);
    }, 4000);
  }
};

window.addEventListener('DOMContentLoaded', () => {
  app.init();
});
