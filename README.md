# 🏦 VaultCore

[![CI](https://github.com/Aman-Maddheshiya/VaultCore/actions/workflows/ci.yml/badge.svg)](https://github.com/Aman-Maddheshiya/VaultCore/actions/workflows/ci.yml)

<p align="center">
  <img src="src/main/resources/static/img/vaultcore-logo.svg" alt="VaultCore Logo" width="280" />
</p>

> A high-performance, double-entry virtual credit ledger service built with **Java 21**, **Spring Boot 4**, and **PostgreSQL 16**. Designed for gaming platforms, loyalty programmes, and internal credits with strict transactional integrity, zero-lost-update concurrency, idempotent execution, and a responsive web UI.

---

## 📌 Highlights

- ⚖️ **Double-Entry Bookkeeping**: Every transaction creates balanced credit and debit ledger entries. The system always balances to zero (`∑ balances == 0`).
- 🔄 **Transfers & Reversals**: Peer-to-peer user transfers (`TRANSFER`) with ascending-UUID locking, plus immutable compensating reversals (`REVERSAL`).
- 🔒 **Deadlock-Free Row-Level Locking**: Pessimistic write locks (`SELECT ... FOR UPDATE`) acquired in strict ascending UUID order across all operations (`TOPUP`, `BONUS`, `SPEND`, `TRANSFER`, `REVERSAL`).
- ⚡ **Strict Idempotency**: Fast-path cache lookup, lock-level recheck, and database unique constraints guarantee that duplicate requests return original results with HTTP `200 OK` without applying side-effects twice.
- 📊 **Insights, Filters & CSV Export**: Balance history sparklines, filterable transaction history, formula-injection-safe CSV export, and transaction ledger drill-down.
- 🛡️ **Authentication, Authorization & Anti-IDOR**: Always-on Spring Security with BCrypt (`strength=12`) credentials, form login + HTTP Basic API auth, session fixation rotation, CSRF protection, strict `script-src 'self'` CSP, brute-force account lockout & IP throttling, per-user authorization, idempotency key ownership enforcement, and non-disclosure (`404`) for third-party transactions. See [SECURITY.md](docs/SECURITY.md).
- 🎨 **Vivid Glass v3 Web UI (`aurora | mint | sunrise | ocean`)**: Offline server-rendered Thymeleaf interface with four config-driven light palettes, vivid drifting backdrop blobs, per-asset colour identities, animated SVG hero/chart reveals, interactive Balance Trend area charts, Activity donut breakdown, guided 3-step transactions, command palette (`Cmd/Ctrl+K`), keyboard shortcuts, and mobile bottom bar.
- 🚀 **Offline-First & CDN-Free**: All styles (`palettes.css`, `tokens.css`, `base.css`, `components.css`, `pages.css`), inline SVG icons, logos, and vanilla scripts are self-contained in the repository with zero external CDN or npm dependencies.
- 🐳 **Production-Ready Docker**: Multi-stage lightweight Alpine build running under a non-root security profile (`appuser`).
- 🧪 **Tested Against H2 & PostgreSQL 16**: Automated H2 (`87` tests) and PostgreSQL 16 Testcontainers (`29` tests) suites covering ledger math, concurrency contention, idempotency, REST APIs, multi-palette rendering, XSS escaping, authentication, authorization/anti-IDOR, lockouts, and reconciliation.

---

## 📸 Web UI Preview (`aurora` Default & Palettes)

| Dashboard (`/`) — `aurora` | Dashboard (`/`) — `mint` |
|:---:|:---:|
| [![Aurora Dashboard](Screenshot/Dashboard.png)](Screenshot/Dashboard.png)<br><sub>*Hero panel, per-asset tinted cards, interactive Balance Trend area chart, and hue-coded Activity donut.*</sub> | [![Mint Dashboard](Screenshot/Mint%20Dashboard.png)](Screenshot/Mint%20Dashboard.png)<br><sub>*Selectable config-driven `mint` palette (`VAULTCORE_UI_PALETTE=mint`).*</sub> |

| Dashboard (`/`) — `sunrise` | Dashboard (`/`) — `ocean` |
|:---:|:---:|
| [![Sunrise Dashboard](Screenshot/Sunrise%20Dashboard.png)](Screenshot/Sunrise%20Dashboard.png)<br><sub>*Warm apricot/coral Glass v3 theme (`VAULTCORE_UI_PALETTE=sunrise`).*</sub> | [![Ocean Dashboard](Screenshot/Ocean%20Dashboard.png)](Screenshot/Ocean%20Dashboard.png)<br><sub>*Cool azure/cyan Glass v3 theme (`VAULTCORE_UI_PALETTE=ocean`).*</sub> |

| Guided Transaction (`/transactions/new`) | Transaction Detail (`/transactions/{id}`) |
|:---:|:---:|
| [![New Transaction](Screenshot/New%20Transaction.png)](Screenshot/New%20Transaction.png)<br><sub>*3-step transaction wizard with colourful choice cards and live before/after preview.*</sub> | [![Transaction Detail](Screenshot/Transaction%20Detail.png)](Screenshot/Transaction%20Detail.png)<br><sub>*Balanced double-entry movement diagram with glowing flow arrow and reversal support.*</sub> |

| History (`/history`) | Ledger Audit (`/audit`) | Mobile View (`360px`) |
|:---:|:---:|:---:|
| [![History](Screenshot/History.png)](Screenshot/History.png)<br><sub>*URL-persisted filters, density toggle, Balance After column, CSV export, and zebra rows.*</sub> | [![Ledger Audit](Screenshot/LadgerAudit.png)](Screenshot/LadgerAudit.png)<br><sub>*Real-time zero-sum reconciliation with success glow banner and Treasury cards.*</sub> | [![Mobile Dashboard](Screenshot/Mobile%20Dashboard.png)](Screenshot/Mobile%20Dashboard.png)<br><sub>*Responsive 360px view with bottom tab bar and zero overflow.*</sub> |

---

## 📖 Documentation Index

| Guide | Description |
|---|---|
| 🎨 [**Web UI & Identity**](docs/UI.md) | Pages, user flows, theming system, logo design, and browser idempotency lifecycle. |
| 🏛️ [**Architecture**](docs/ARCHITECTURE.md) | System layers, request lifecycles, design rationale, and enhancements over legacy systems. |
| 🗄️ [**Database & Ledger**](docs/DATABASE.md) | Entity schemas, constraints, invariants, audit queries, and seed data. |
| 🔌 [**API Reference**](docs/API.md) | Endpoints, JSON payloads, HTTP status codes, error models, and curl examples. |
| 🛡️ [**Concurrency & Idempotency**](docs/CONCURRENCY_AND_IDEMPOTENCY.md) | Locking hierarchy, deadlock prevention, race recovery, and performance trade-offs. |
| 🔐 [**Security & Authorization**](docs/SECURITY.md) | Authentication, role matrix, anti-IDOR rules, lockouts, CSP, and prod guardrails. |
| 🧪 [**Testing Strategy**](docs/TESTING.md) | Unit, integration, web slice, UI template, security, and multithreaded concurrency tests. |
| 📋 [**Implementation Plan**](docs/IMPLEMENTATION_PLAN.md) | Staged milestone roadmap and definitions of done. |
| 📜 [**Commit History Plan**](docs/COMMIT_PLAN.md) | Milestone development commits with exact git command blueprints. |

---

## 🛠️ Technology Stack

| Layer | Technology | Purpose |
|---|---|---|
| **Language** | Java 21 (LTS) | Modern language features, records for immutable DTOs, clean architecture |
| **Framework** | Spring Boot 4.0.2 | Declarative transaction management (`@Transactional`) and Spring Data JPA |
| **Templates** | Thymeleaf 3 | Server-rendered semantic HTML with offline CSS and vanilla JavaScript |
| **Database** | PostgreSQL 16 | ACID transactions, row-level locking (`PESSIMISTIC_WRITE`), unique constraints |
| **API Docs** | SpringDoc OpenAPI 3.0 | Automated OpenAPI 3.0 specification and customized Swagger UI |
| **Testing** | JUnit 5 + AssertJ + H2 | In-memory PostgreSQL compatibility mode test suite (no external dependencies required) |
| **Deployment** | Docker & Docker Compose | Containerized multi-stage build running as a non-root user (`appuser`) |

---

## 🚀 Quick Start

### Option 1: Docker Compose (Recommended)

Run PostgreSQL and the application container with a single command:

```bash
docker compose up --build
```

- **VaultCore Web UI**: `http://localhost:8080/`
- **New Transaction / Transfer Form**: `http://localhost:8080/transactions/new`
- **Transaction History & CSV Export**: `http://localhost:8080/history`
- **Ledger Audit & Reconciliation**: `http://localhost:8080/audit` (`ADMIN`)
- **Admin Setup**: `http://localhost:8080/admin` (`ADMIN`)
- **Login / Register**: `http://localhost:8080/login` · `http://localhost:8080/register`
- **Dev Seed Credentials** *(local/dev profiles only; disabled in `prod`)*: User `aditisingh@gmail.com` / `VaultCoreUser!2026` · User `priyajha@gmail.com` / `VaultCoreUser!2026` · Admin `admin@vaultcore.local` / `VaultCoreAdmin!2026`
- **Base REST API URL**: `http://localhost:8080/api/v1`
- **Actuator Health & Metrics**: `http://localhost:8080/actuator/health`
- **Interactive Swagger UI**: `http://localhost:8080/swagger-ui.html`
- **OpenAPI 3.0 Spec**: `http://localhost:8080/v3/api-docs`

---

### Option 2: Run Locally

**Prerequisites**: JDK 21 and a running PostgreSQL 16 instance.

1. Ensure the wrapper script is executable:
   ```bash
   chmod +x gradlew
   ```
2. Create the target PostgreSQL database:
   ```bash
   createdb vaultcore
   ```
3. Start the Spring Boot application:
   ```bash
   ./gradlew bootRun
   ```

---

## 🧪 Running Tests

The default test suite runs on an in-memory H2 database in PostgreSQL compatibility mode (no Docker required). A dedicated Testcontainers suite verifies concurrency, Flyway migrations, and PostgreSQL 16 semantics against real PostgreSQL.

```bash
# Run all H2 Unit, Integration, Web, UI, Security, and Concurrency tests
./gradlew test

# Run PostgreSQL 16 Testcontainers suite (requires Docker; auto-skips if Docker is unavailable)
./gradlew postgresTest

# Run only UI tests
./gradlew test --tests '*UiControllerTest'

# Run only concurrency contention tests
./gradlew test --tests '*ConcurrencyIntegrationTest'
```

---

## ⚙️ Configuration Reference

All environment variables come with defaults matching the Docker Compose setup:

| Variable | Default | Purpose |
|---|---|---|
| `PORT` | `8080` | Port on which the HTTP server listens |
| `SPRING_DATASOURCE_URL` | `jdbc:postgresql://localhost:5432/vaultcore` | JDBC connection string |
| `SPRING_DATASOURCE_USERNAME` | `postgres` | Database username |
| `SPRING_DATASOURCE_PASSWORD` | `postgres` | Database password |
| `SPRING_JPA_HIBERNATE_DDL_AUTO` | `validate` | Hibernate schema mode (`validate` with Flyway) |
| `SPRING_FLYWAY_ENABLED` | `true` | Enables Flyway versioned schema migrations |
| `SPRING_FLYWAY_BASELINE_ON_MIGRATE` | `false` | Set `true` once when upgrading an existing pre-Flyway database |
| `VAULTCORE_SEED_ENABLED` | `true` | Enables or disables automatic reference data seeding on boot |
| `VAULTCORE_MAX_REQUEST_BYTES` | `65536` | Maximum JSON API request body size in bytes (`413` above limit) |
| `VAULTCORE_RECONCILIATION_ENABLED` | `true` | Enables scheduled read-only ledger reconciliation |
| `VAULTCORE_RECONCILIATION_INTERVAL_MS` | `300000` | Delay between reconciliation runs in milliseconds (5 minutes) |
| `VAULTCORE_SECURITY_ENABLED` | `false` | Enables Spring Security (`ADMIN` and `CLIENT` roles) |
| `VAULTCORE_ADMIN_USERNAME` | `admin` | Admin username for form login / HTTP Basic when security is enabled |
| `VAULTCORE_ADMIN_PASSWORD` | *(empty)* | Required when security is enabled; BCrypt-hashed in memory |
| `VAULTCORE_CLIENT_API_KEY` | *(empty)* | Required when security is enabled; matched via `X-API-Key` header |

---

## 🌐 API Overview

### 1. Execute Transaction
`POST /api/v1/transactions`

Executes a `TOPUP`, `BONUS`, or `SPEND` operation.
- Returns **`201 Created`** for new transactions.
- Returns **`200 OK`** for idempotent replays (with exact historical `balanceAfter`).

#### Request Example (`TOPUP`, Admin)
```bash
curl -u "admin@vaultcore.local:VaultCoreAdmin!2026" \
  -X POST http://localhost:8080/api/v1/transactions \
  -H "Content-Type: application/json" \
  -d '{
    "type": "TOPUP",
    "email": "aditisingh@gmail.com",
    "assetCode": "GOLD_COINS",
    "amount": 100,
    "idempotencyKey": "topup-aditi-001"
  }'
```

#### Response (`201 Created`)
```json
{
  "transactionId": "550e8400-e29b-41d4-a716-446655440000",
  "transactionType": "TOPUP",
  "amount": 100,
  "balanceAfter": 600,
  "status": "SUCCESS",
  "createdAt": "2026-11-16T12:00:00.123456Z"
}
```

---

### 2. Check Wallet Balances (Authenticated Principal)
- Single asset: `GET /api/v1/balance?assetCode={assetCode}` (also supported at `/api/v1/wallet/balance`)
- All assets: `GET /api/v1/balances` (optional `?email=` allowed for `ADMIN` only)

#### Response (`GET /api/v1/balances` as `aditisingh@gmail.com`)
```json
[
  { "assetCode": "GOLD_COINS", "assetName": "Gold Coins", "balance": 600 },
  { "assetCode": "DIAMONDS", "assetName": "Diamonds", "balance": 0 },
  { "assetCode": "LOYALTY_POINTS", "assetName": "Loyalty Points", "balance": 0 }
]
```

---

### 3. Transaction History
`GET /api/v1/transactions?page={page}&size={size}`

Returns transactions involving accounts owned by the authenticated user (or target user for `ADMIN`), ordered newest first. Optional `page` and `size` parameters provide pagination while maintaining a plain array response format.

#### Response (`200 OK`)
```json
[
  {
    "transactionId": "550e8400-e29b-41d4-a716-446655440000",
    "transactionType": "TOPUP",
    "amount": 100,
    "assetCode": "GOLD_COINS",
    "status": "SUCCESS",
    "createdAt": "2026-11-16T12:00:00.123456Z"
  }
]
```

---

### 4. Ledger Reconciliation Audit (`ADMIN`)
`GET /api/v1/audit/reconciliation`

Verifies that the entire system balances to zero (`∑ balances == 0`), lists Treasury accounts, and proves that 100% of cached balances equal their ledger entry sums.

---

## 🎯 Core Correctness Guarantees

```
Client Request
      │
      ▼
Idempotency Fast-Path Check ────[Found]───► Replay Historical Response (HTTP 200)
      │
      ▼
Resolve Account IDs (No entity loading to prevent stale persistence context)
      │
      ▼
Ordered Row Lock: SELECT ... FOR UPDATE (min(UUID) first, max(UUID) second)
      │
      ▼
Lock-level Idempotency Re-check ────[Found]───► Replay Historical Response (HTTP 200)
      │
      ▼
Balance Validation (USER balance >= amount for SPEND)
      │
      ▼
Execute Double-Entry:
  - Account 1: Cached Balance Update
  - Account 2: Cached Balance Update
  - Insert Transaction (flushed)
  - Insert 2 Ledger Entries (DEBIT + CREDIT with balanceAfter)
      │
      ▼
Commit Transaction & Release Row Locks ───► Return New Response (HTTP 201)
```

1. **Double-Entry Principle**:
   - Every movement creates 1 debit entry and 1 credit entry.
   - For every account: `Balance = ∑ Credits - ∑ Debits`.
   - Across the entire system: `∑ Account Balances = 0`.
2. **Deadlock Elimination**:
   - Every write locks two accounts: the user account and the asset's Treasury account.
   - Locks are strictly acquired in ascending UUID order (`id1.compareTo(id2) < 0`), preventing cyclical locking deadlocks.
3. **Idempotency with True Historical State**:
   - Stored in append-only `ledger_entries.balance_after`.
   - Repeated requests with the same `idempotencyKey` return the historical balance at transaction time, even if subsequent transactions modified the balance.
4. **Clean Failure Boundaries**:
   - Rejections (insufficient funds, invalid assets) roll back completely and never consume the idempotency key, allowing safe client retries.

---

## 🌱 Default Seed Data

Populated on startup by `DataSeeder` through real ledger transactions:

| Asset | Code | User | Role | Opening Balance |
|---|---|---|---|---|
| **Gold Coins** | `GOLD_COINS` | Aditi Singh (`aditisingh@gmail.com`) | User | **500** |
| **Gold Coins** | `GOLD_COINS` | Priya Jha (`priyajha@gmail.com`) | User | **300** |
| **Gold Coins** | `GOLD_COINS` | *Treasury* | System | **-800** |
| **Diamonds** | `DIAMONDS` | Aditi Singh & Priya Jha | User | **0** |
| **Loyalty Points** | `LOYALTY_POINTS` | *Treasury* | System | **0** |

---

## 🎨 UI Palette Configuration

VaultCore supports four vivid light-glass palettes via `vaultcore.ui.palette` (`VAULTCORE_UI_PALETTE`): `aurora` (default), `mint`, `sunrise`, and `ocean`.

```bash
VAULTCORE_UI_PALETTE=mint docker compose up --build
```

---

## ⚠️ Known Limitations

- **Single Treasury Row Serialization**: Every `TOPUP`, `BONUS`, `SPEND`, and Treasury-backed `REVERSAL` for an asset locks that asset's single `SYSTEM` account row (`SELECT ... FOR UPDATE`), serializing throughput per asset. Sharding the Treasury (`hash(user) % N`) is documented in [CONCURRENCY_AND_IDEMPOTENCY.md](docs/CONCURRENCY_AND_IDEMPOTENCY.md).
- **Upgrading Pre-Flyway Databases**: Databases originally created with `spring.jpa.hibernate.ddl-auto=update` before Flyway was introduced must set `SPRING_FLYWAY_BASELINE_ON_MIGRATE=true` (with baseline version `1`) on the first startup so Flyway baselines `V1` and applies `V2+`.
- **Production Profile Requirements**: In `SPRING_PROFILES_ACTIVE=prod`, `VAULTCORE_ADMIN_PASSWORD` is mandatory (`>= 12` characters and not the dev default) or startup fails fast; dev seed passwords are unset (`password_hash=NULL`). Set `VAULTCORE_SESSION_COOKIE_SECURE=true` behind HTTPS.
- **Browser UI Verification**: Live desktop (`1440px`) and mobile (`360px`) screenshots, reduced motion, fallback rendering, and overflow checks across all four palettes are recorded in [UI_VERIFICATION.md](docs/UI_VERIFICATION.md); latest authentication & authorization checks are recorded in [AUTH_VERIFICATION.md](docs/AUTH_VERIFICATION.md).

---

## 📝 License

Distributed under the MIT License.
