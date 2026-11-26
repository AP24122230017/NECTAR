# NECTAR 2.0

NECTAR is an educational, multi-user CHIX/INR exchange simulator. It uses
virtual balances only: it does not handle real money or cryptocurrency and
does not connect to external exchanges.

## Technology

- Java 26, Maven, built-in `HttpServer`
- JDBC, HikariCP, MySQL 8 and Flyway
- Jackson, Bouncy Castle and Argon2id password hashing
- HTML, CSS and JavaScript frontend
- Separate FastAPI AI service

## Current implementation checklist

- [x] Student registration/login, hashed passwords, sessions, logout and TOTP APIs
- [x] MySQL schema migrations, connection pool and database health check
- [x] Virtual INR/CHIX wallets, reservations and ledger reconciliation
- [x] Market/limit orders, price-time order book, partial fills and settlement
- [x] Signed P2P CHIX transfers, nonce and idempotency checks
- [x] Four simulated bot strategies, admin APIs and audit-chain verification
- [x] FastAPI market/fraud/bot endpoints with Java-side fallbacks
- [x] Static dashboard and API polling for market updates
- [ ] WebSocket push updates; the current UI polls every three seconds
- [ ] Enforcement of configured bot order-value and total-exposure limits
- [ ] Full admin UI for bot controls, trade/order monitoring and health status
- [ ] Persistent/private signing-key recovery; browser-generated private keys are
  held only in page memory
- [ ] Trained ML models; current AI outputs are explicit heuristic/rule-based
  estimates, not trained-model predictions
- [ ] TLS deployment configuration; local development currently uses HTTP

The chart uses recorded trades only. A seeded/default ticker value is not a
market trade and is not plotted as one.

## Configuration

Set the following environment variables in the VS Code launch environment or
the PowerShell session that starts the application:

- `NECTAR_DB_URL`
- `NECTAR_DB_USERNAME`
- `NECTAR_DB_PASSWORD`
- `NECTAR_ADMIN_USERNAME`
- `NECTAR_ADMIN_EMAIL`
- `NECTAR_ADMIN_PASSWORD`

Database credentials and admin credentials must not be committed or printed.
The application does not create an administrator with a hardcoded password.
If the admin bootstrap variables are absent, it logs a warning and skips
creating a new admin account. Existing admin accounts are not modified.

The AI service defaults to `http://127.0.0.1:8001`; override it with
`NECTAR_AI_SERVICE_URL` if needed.

## Database migrations

Migrations are explicit; application startup does not alter the schema. Back up
the target database and review the pending Flyway migrations before applying
them. Do not edit migrations that have already been applied.

From PowerShell, build the runtime classpath and run the migration utility:

```powershell
mvn dependency:build-classpath "-Dmdep.outputFile=target/dependency-classpath.txt"
$classpath = "target\classes;" + (Get-Content target\dependency-classpath.txt -Raw).Trim()
java --add-modules jdk.httpserver -cp $classpath com.nectar.persistence.FlywayMigrationRunner
```

## Run the application

```powershell
mvn clean package
mvn dependency:build-classpath "-Dmdep.outputFile=target/dependency-classpath.txt"
$classpath = "target\classes;" + (Get-Content target\dependency-classpath.txt -Raw).Trim()
java --add-modules jdk.httpserver -cp $classpath com.nectar.NectarApplication
```

Open `http://127.0.0.1:8080/`. Health is available at `/health`.

The database must be running, configured and already migrated before the
application starts.

## Run the AI service

In another PowerShell terminal:

```powershell
python -m pip install -r ai_service\requirements.txt
Set-Location ai_service
python -m uvicorn main:app --host 127.0.0.1 --port 8001
```

Test it with `python -m pytest -q` from `ai_service`.
Market direction, fraud scores and bot recommendations are heuristic rules and
rolling-statistic calculations. There is no trained model or claim of
financial/investment accuracy. Java remains authoritative for wallets, orders,
settlement and ledger entries; the AI service cannot modify financial state.

## API overview

| Area | Routes |
| --- | --- |
| Authentication | `POST /api/auth/register`, `/login`, `/verify-2fa`, `/logout`; `GET /api/auth/me` |
| Wallet | `GET /api/wallet`, `/ledger`, `/reconcile` |
| Orders | `POST /api/orders`; `DELETE /api/orders/{id}`; `GET /api/orders/open`, `/history` |
| Market | `GET /api/market/order-book`, `/trades`, `/ticker` |
| Portfolio | `GET /api/portfolio` |
| P2P | `POST /api/transfers/resolve`, `/api/transfers`; `GET /api/transfers` |
| Signing keys | `POST` and `GET /api/security/keys` |
| AI | `GET /api/ai/market-intelligence`, `/predictions`, `/fraud-assessments`, `/bot-recommendations` |
| Admin | `/api/admin/users`, `/bots`, `/bot-activity`, `/security-events`, `/health`; `POST /api/admin/audit/verify` |

Protected routes require an active session cookie or a Bearer token. Admin
routes perform a server-side role check. A market order uses a 5% collar from
the best opposing quote and cancels any unfilled remainder.

## Tests

Pure Java tests can run without MySQL:

```powershell
mvn -Dtest=EcdsaSignatureServiceTest,AuditLogCanonicalizationTest test
```

Database integration tests use `NECTAR_TEST_DB_URL`,
`NECTAR_TEST_DB_USERNAME` and `NECTAR_TEST_DB_PASSWORD`. They intentionally
refuse to use the `nectar_db` application database. Create and migrate a
separate disposable MySQL test database first; test records are retained and
are not deleted by the suite.

```powershell
$classpath = "target\classes;" + (Get-Content target\dependency-classpath.txt -Raw).Trim()
java --add-modules jdk.httpserver -cp $classpath com.nectar.persistence.FlywayMigrationRunner --test
mvn clean verify
```

Without a dedicated test database, MySQL-backed tests are skipped. A skipped
integration test is not evidence that the database workflow passed.

## Demonstration workflow

1. Start MySQL and apply migrations to an isolated demo database.
2. Start the optional AI service, then start NECTAR.
3. Register two student accounts; verify each one-time virtual INR grant.
4. Let the liquidity bot post an ask; have Student A buy a small amount of CHIX.
5. Student A places a sell limit order; Student B places a compatible buy order.
6. Confirm fills, wallet reservations, ledger entries, trade history and
   portfolio values.
7. Test P2P with a registered browser signing key and verify the transfer on
   both accounts.
8. Use the admin audit endpoint to verify the hash chain.

Keep demonstrations and integration tests on disposable databases. Never edit,
delete, truncate or reset existing financial or audit records to make a test
pass.
