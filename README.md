# Zen Accounting App

[![CI](https://github.com/ambani-elphas/zen-accounting-app/actions/workflows/ci.yml/badge.svg)](https://github.com/ambani-elphas/zen-accounting-app/actions/workflows/ci.yml)

A Spring Boot accounting API with a built-in dashboard. It tracks income and expense transactions, with filtering and pagination, running balances, per-category summaries and localized messages (English, Spanish and French).

## Features

- **Read/write datasource routing:** writes go to a primary datasource and reads to a separate one (`app.datasource.writer.*` and `app.datasource.reader.*`), so a read replica can be added in deployed environments.
- **Database-side aggregation:** dashboard and summary endpoints use aggregate queries, not in-memory processing, to keep memory use low as data grows.
- **Bounded caching:** Caffeine cache with a 5-minute TTL and a size limit for summary and dashboard reads.
- **Pagination and filtering** by type, category and description.
- **i18n:** API and dashboard messages follow the `Accept-Language` header (`en`, `es`, `fr`).
- **Centralized error handling** with consistent API error responses.

## Tech stack

Java 17 · Spring Boot · Spring Data JPA · H2 (local) · Caffeine · Maven · vanilla JS dashboard

## Prerequisites

- Java 17+
- Maven 3.9+

## Run

Every page and API call needs a signed-in user. Choose the passwords before you start the app:

```bash
export APP_SECURITY_VIEWER_PASSWORD='choose-a-long-password'
export APP_SECURITY_ACCOUNTANT_PASSWORD='choose-another-long-password'
mvn spring-boot:run
```

Then open `http://localhost:8080` and sign in when the browser asks.

| User | Can |
|---|---|
| `viewer` | See the dashboard and read transactions and summaries |
| `accountant` | Everything `viewer` can, plus create, edit and delete transactions, and read the audit trail |

A user with no password set cannot sign in. For API calls, send HTTP Basic credentials, and for `POST`, `PUT` and `DELETE` also send the `XSRF-TOKEN` cookie value in an `X-XSRF-TOKEN` header (the dashboard does this for you).

By default the writer and reader datasources both point to the same in-memory H2 database. The H2 console is off unless you run with the `dev` profile (`mvn spring-boot:run -Dspring-boot.run.profiles=dev`). It is then at `http://localhost:8080/h2-console` for the `accountant` user (JDBC URL `jdbc:h2:mem:accountingdb`, user `sa`, blank password).

## Security notes

This is a learning project and is **not production-ready yet**. The [threat model](docs/threat-model.md) lists every known risk, and the checklist below tracks the fixes:

- [x] Add authentication and role-based authorization (Spring Security) ([S-01](docs/threat-model.md))
- [x] Turn off the H2 console outside the `dev` profile ([E-01](docs/threat-model.md))
- [x] Write a STRIDE threat model ([docs/threat-model.md](docs/threat-model.md))
- [x] Fix the broken merges so `main` compiles, and add a CI build and test gate ([CI workflow](.github/workflows/ci.yml))
- [x] Fix stored XSS in the dashboard (`innerHTML` → `textContent`) and add a Content-Security-Policy ([X-01](docs/threat-model.md))
- [ ] Upgrade Spring Boot (3.3 is out of open-source support)
- [x] Add CodeQL, Semgrep, Dependabot and an OWASP ZAP baseline scan to CI ([findings](docs/security-ci.md))
- [x] Add a tamper-evident (hash-chained) audit log for transaction changes ([T-02](docs/threat-model.md))
- [x] Split the code into controller, service, repository, domain, DTO, config and security packages, with a 70% coverage gate

## API

### Create transaction

```http
POST /api/transactions
Content-Type: application/json

{
  "description": "Client payment",
  "category": "Revenue",
  "amount": 1200.00,
  "type": "INCOME"
}
```

Supported `type` values:
- `INCOME`
- `EXPENSE`

### Update transaction

```http
PUT /api/transactions/{id}
Content-Type: application/json

{
  "description": "Updated payment",
  "category": "Consulting",
  "amount": 1400.00,
  "type": "INCOME"
}
```

### List transactions

```http
GET /api/transactions
```

The list endpoint is paginated to handle larger datasets efficiently.

Optional query params:
- `page` (zero-based, default `0`)
- `size` (default `25`, max `200`)
- `type` (`INCOME` or `EXPENSE`)
- `category` (case-insensitive exact match)
- `description` (case-insensitive contains search)

Example:

```http
GET /api/transactions?page=0&size=25&type=EXPENSE&category=operations
```

Response shape:

```json
{
  "items": [],
  "page": 0,
  "size": 25,
  "totalItems": 0,
  "totalPages": 0
}
```

### Get transaction by id

```http
GET /api/transactions/{id}
```

### Delete transaction

```http
DELETE /api/transactions/{id}
```


### Get dashboard payload (used by UI)

The dashboard endpoint returns pre-aggregated totals, newest activity, and top category summaries so the UI stays fast as transaction volume grows.

```http
GET /api/transactions/dashboard
```

Response shape:

```json
{
  "transactionCount": 12,
  "income": 4500.0,
  "expenses": 1700.0,
  "balance": 2800.0,
  "recentTransactions": [
    {
      "id": "...",
      "description": "Hosting",
      "category": "Operations",
      "amount": 200.0,
      "type": "EXPENSE",
      "createdAt": "2026-01-01T10:00:00Z"
    }
  ],
  "topCategories": [
    {
      "category": "Revenue",
      "income": 4500.0,
      "expenses": 0.0,
      "balance": 4500.0
    }
  ]
}
```

### Get overall summary

```http
GET /api/transactions/summary
```

Response shape:

```json
{
  "income": 1200.0,
  "expenses": 400.0,
  "balance": 800.0
}
```

### Get summary by category

```http
GET /api/transactions/summary/by-category
```

Response shape:

```json
[
  {
    "category": "Operations",
    "income": 0.0,
    "expenses": 200.0,
    "balance": -200.0
  },
  {
    "category": "Revenue",
    "income": 1200.0,
    "expenses": 0.0,
    "balance": 1200.0
  }
]
```

### Audit trail (accountant only)

Every create, update and delete is written to an append-only audit trail in the same database transaction as the change. Each entry records who made the change, when, and the transaction's values, and it includes the SHA-256 hash of the entry before it. Editing, deleting or reordering any entry breaks the chain.

```http
GET /api/audit?page=0&size=50
```

Newest first. Each item looks like this:

```json
{
  "seq": 42,
  "occurredAt": "2026-12-10T17:04:11.512Z",
  "actor": "accountant",
  "action": "UPDATE",
  "transactionId": "8f2c1c5e-6f0a-4c56-9d0e-3b1e6a0b9a11",
  "details": { "description": "Hosting", "category": "Operations", "amount": "200.00", "type": "EXPENSE", "createdAt": "2026-12-10T16:58:02.104Z" },
  "previousHash": "3b5d…",
  "hash": "9e1f…"
}
```

```http
GET /api/audit/verify
```

Recomputes every hash and checks every link:

```json
{ "valid": true, "entriesChecked": 42, "headSeq": 42, "headHash": "9e1f…", "firstInvalidSeq": null, "problem": null }
```

If someone edits or deletes rows in the database, `valid` is `false`, and `firstInvalidSeq` and `problem` say where and what. Verification always reads from the primary database, not a replica. To catch someone rewriting the entire log, write down `headHash` now and then somewhere the database admin can't change (a ticket, a signed commit): a later check that ends at a different hash for the same `headSeq` means the history was replaced.

## Project structure

Everything lives under `com.example.accounting`, one package per layer:

| Package | What's in it |
|---|---|
| `controller` | REST endpoints (`/api/transactions`, `/api/audit`) and the error handler that turns exceptions into API responses |
| `service` | Business logic: transactions, the audit trail, and the not-found exception |
| `repository` | Spring Data repositories, query specifications and aggregate projections |
| `domain` | JPA entities, enums and the audit hash chain |
| `dto` | Request and response records the API reads and writes |
| `config` | Caching and the read/write datasource routing |
| `security` | Spring Security setup and the browser security headers filter |

Controllers only talk to services, services own transactions, and only repositories touch the database.

## Test

```bash
mvn verify
```

This runs every test and writes a coverage report to `target/site/jacoco/index.html`. The build fails if line coverage drops below 70%. CI posts the coverage per package in each run's summary.
