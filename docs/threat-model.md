# Threat Model: Zen Accounting App

| | |
|---|---|
| **Method** | STRIDE per element, from a data-flow diagram |
| **Scope** | Code on `main` as of 2026-12-05 (commit `1219eb4`) |
| **Author** | Ambani Elphas |
| **Status** | v1: baseline before any security hardening |

## 1. System overview

Zen Accounting App (repo `zen-accounting-app`) is a Spring Boot 3.3 REST API plus a static HTML/JS dashboard. It records income and expense transactions and serves aggregate summaries.

- **API:** `/api/transactions` handles CRUD, filtered and paginated listing, `/summary`, `/summary/by-category` and `/dashboard`.
- **UI:** `index.html` and `app.js` are served from `/` and call the API with `fetch`.
- **Data:** JPA entity `TransactionEntity` holds description, category, amount, type and createdAt. A `ReplicationRoutingDataSource` sends read-only transactions to a reader datasource and everything else to a writer. Locally, both point at the same in-memory H2 database.
- **Cache:** Caffeine caches `balanceSummary`, `categorySummaries` and `dashboardSummary` (5-minute TTL, 500 entries). Every write evicts all entries.
- **Admin surface:** the H2 web console is enabled at `/h2-console`.

### Assets

| Asset | Why it matters |
|---|---|
| Transaction records | Financial data. Integrity is critical, and confidentiality matters once real data is stored. |
| Aggregated balances | Drive decisions. Wrong totals are an integrity failure even when the raw rows are intact. |
| Database and its credentials | Full control of all data, and through H2, possibly of the host. |
| Service availability | Users can't record or view finances if it's down. |
| Source and build pipeline | Whatever ships is what gets built from `main`. |

### Assumptions

1. The app is meant to become a multi-user service reachable over a network. Today it has no users or identities at all.
2. In production, H2 would be replaced by a real primary database with a read replica (that's what the writer/reader config is for).
3. TLS would be terminated by a reverse proxy or load balancer in front of the app.

## 2. Data-flow diagram

```mermaid
flowchart LR
    subgraph Internet["Untrusted: Internet"]
        U["User browser<br/>(dashboard UI)"]
        A["Any HTTP client<br/>(curl, scripts, attacker)"]
    end

    subgraph App["Trust boundary: application host"]
        S["Static files<br/>index.html / app.js"]
        C["TransactionController<br/>/api/transactions/**"]
        SV["TransactionService"]
        K[("Caffeine cache<br/>summaries")]
        R["ReplicationRoutingDataSource"]
        H["H2 web console<br/>/h2-console"]
    end

    subgraph Data["Trust boundary: data tier"]
        W[("Writer DB")]
        RD[("Reader DB / replica")]
    end

    U -- "HTTP GET /" --> S
    U -- "HTTP JSON (fetch)" --> C
    A -- "HTTP JSON" --> C
    A -. "HTTP (if reachable)" .-> H
    C --> SV
    SV <--> K
    SV --> R
    R -- "read-write tx" --> W
    R -- "read-only tx" --> RD
    H -- "raw SQL" --> W
```

**Trust boundaries crossed:**
- **TB1, Internet → app:** every API call and static file request. No authentication, authorization or rate limiting today.
- **TB2, app → data tier:** JDBC as `sa` with a blank password.
- **TB3, browser rendering:** data from the API is written into the page DOM. The browser trusts whatever the API returns.

## 3. Findings (STRIDE)

Each finding has a rough **Likelihood × Impact** rating (L/M/H) and an overall severity.

### 🔴 Critical

#### T-01 Build is broken on `main` (bad merges)
*STRIDE: Tampering (integrity of what ships)*

Merges of the `codex/*` branches left both versions of the code stacked together in several files:
- `GlobalExceptionHandler.java`: stray `}` and duplicate `return` statements (lines 33–64)
- `TransactionRequest.java`: the record declares every component twice with no separating comma (lines 10–19)
- `TransactionNotFoundException.java`: duplicate constructor inside `getTransactionId()` (lines 14–18)
- `app.js`: duplicate `refreshDashboard` declaration, duplicate `fetch` calls, a submit handler registered twice
- `index.html`: two copies of the header, form and tables

`main` doesn't compile, so no tests run, and nothing stops a broken or tampered change from merging. The duplicated submit listener in `app.js` would also create **two transactions per form submit** once the code builds.

- **Likelihood/Impact:** H / H
- **Mitigation:** fix the merges, add a CI build and test workflow, and require it to pass before merging to `main` (branch protection). *Roadmap #15, #17.*

#### S-01 No authentication on any endpoint
*STRIDE: Spoofing, Elevation of privilege*

There's no Spring Security dependency. Anyone who can reach the port can create, read, update and delete any transaction, and read all summaries.

- **Likelihood/Impact:** H / H
- **Mitigation:** add Spring Security with JWT or OAuth2 resource-server auth, deny by default, and require authentication on `/api/**`. *Roadmap #13.*
- **Status: fixed (#13).** `SecurityConfig` denies by default: every request needs a signed-in user (HTTP Basic), `viewer` can only read and `accountant` can also write. Passwords come from environment variables and are stored as bcrypt hashes; a user with no password set cannot sign in. `SecurityTest` covers anonymous access, wrong passwords and each role. JWT/OAuth2 is left for later; it matters once there are clients other than the dashboard.

#### E-01 H2 console enabled with a blank `sa` password
*STRIDE: Elevation of privilege, Information disclosure*

`application.properties` sets `spring.h2.console.enabled=true` in every profile, with user `sa` and an empty password. The console runs arbitrary SQL, and H2 SQL can define Java functions (`CREATE ALIAS`), so console access can mean **code execution on the host**. Spring Boot only accepts console connections from localhost by default, which limits exposure. But a reverse proxy on the same host makes remote requests look local, and the setting is one property away from being opened up.

- **Likelihood/Impact:** M / H
- **Mitigation:** enable the console only in a `dev` profile, never ship H2 to production, and use a non-default user with a strong password from a secrets manager. *Roadmap #13, #58.*
- **Status: partly fixed (#13).** The console is off unless the `dev` profile is active, and even then only the `accountant` user can open it. `SecurityTest` checks that `/h2-console` is a 404 by default. Moving the database user and password to a secrets manager is still open (#58).

### 🟠 High

#### X-01 Stored XSS in the dashboard
*STRIDE: Tampering, Elevation of privilege (in the victim's browser)*

`app.js` builds table rows with template strings assigned to `innerHTML`:

```js
// app.js line 101
row.innerHTML = `<td>${tx.description}</td><td>${tx.category}</td>...`;
// app.js line 110
row.innerHTML = `<td>${category.category}</td>...`;
```

`description` and `category` come straight from user input and are stored unchanged (the server only trims them and normalizes letter case). A transaction with the description `<img src=x onerror=alert(document.domain)>` runs script in every browser that opens the dashboard. Once authentication exists, this becomes session theft and actions taken as the victim.

- **Likelihood/Impact:** H / M today, H once there are users
- **Mitigation:** build cells with `textContent` (or `document.createElement` + `textContent`), and add a strict Content-Security-Policy (`script-src 'self'`, no inline scripts). *Roadmap #22.*
- **Status: fixed (#22).** `app.js` now writes every cell with `textContent` through `renderRows()`, and `SecurityHeadersFilter` sends a strict CSP (`script-src 'self'`, `object-src 'none'`, `frame-ancestors 'none'`, no `unsafe-inline`) plus `nosniff`, `X-Frame-Options: DENY` and `Referrer-Policy: no-referrer`. `XssProtectionTest` fails the build if an HTML sink or inline script comes back. The H2 console is excluded from the CSP until E-01 is fixed.

#### T-02 Anyone can change or delete any record, and nothing records it
*STRIDE: Tampering, Repudiation*

`PUT /api/transactions/{id}` overwrites a row in place and `DELETE` removes it permanently. There's no ownership check, no `updatedAt`, no record of who changed what, and no optimistic locking, so concurrent edits silently overwrite each other.

- **Likelihood/Impact:** H / H (for financial records)
- **Mitigation:** authorization per record or tenant, an append-only, hash-chained audit log, soft deletes, and `@Version` optimistic locking. *Roadmap #13, #16.*
- **Status: partly fixed (#13, #16).** Only the `accountant` role can change records (#13). Every create, update and delete now writes an entry to an append-only, SHA-256 hash-chained audit trail in the same database transaction, recording who, when and the values (a deleted record's last state is kept). `GET /api/audit/verify` finds edited, missing or reordered entries, and `AuditLogTest` proves it by tampering with the table. Soft deletes and `@Version` optimistic locking are still open.

#### I-01 Global summary caches will leak data across users
*STRIDE: Information disclosure (latent)*

The `balanceSummary`, `categorySummaries` and `dashboardSummary` caches use no key, so there's one entry for everyone. That's correct while there's a single shared ledger. Once per-user or per-tenant data is added, the first user's totals would be served to everyone for up to 5 minutes.

- **Likelihood/Impact:** M / H (when multi-user is added)
- **Mitigation:** include the user or tenant ID in every cache key (`@Cacheable(key = "#tenantId")`) and add a test that proves isolation. *Roadmap #75.*

#### D-01 Unpatched framework: Spring Boot 3.3.4
*STRIDE: affects all categories via known CVEs*

The project is pinned to Spring Boot 3.3.4. Open-source support for the 3.3 line ended on 30 June 2025, and 3.3.4 isn't even the last 3.3 patch, so Spring, Tomcat, Jackson and H2 fixes since then are missing.

- **Likelihood/Impact:** M / H
- **Mitigation:** upgrade to a supported Spring Boot line (4.0 or 4.1), and enable Dependabot plus a dependency scanner (OWASP Dependency-Check or `mvn org.owasp:dependency-check-maven:check`) in CI. *Roadmap #15, #26.*

### 🟡 Medium

#### D-02 No rate limiting or request-size limits
*STRIDE: Denial of service*

There's no throttling on any endpoint. Every write evicts all three caches (`@CacheEvict(allEntries = true)`), so a burst of small POSTs forces every dashboard read back to the database. `description` searches use `LIKE '%term%'`, which can't use an index and scans the whole table on large data sets. JSON body size isn't explicitly limited.

- **Mitigation:** rate limiting per client or user (bucket4j or Redis), a cap on JSON body size, and debounced cache eviction or targeted refreshes. *Roadmap #23.*

#### V-01 Input validation gaps cause 500 errors
*STRIDE: Tampering, Denial of service*

`TransactionRequest` checks `@NotBlank` and `@DecimalMin("0.01")` but sets no maximum length and no maximum amount or scale. The database column is `precision 19, scale 2`, and the string columns default to 255 characters. Over-long strings or huge amounts fail at the database and come back as unhandled 500 errors, not clean 400s. Amounts with more than two decimal places may be silently rounded.

- **Mitigation:** add `@Size(max = 255)` on text, `@Digits(integer = 17, fraction = 2)` and `@DecimalMax` on amount, and a `DataIntegrityViolationException` handler that returns 400.

#### I-02 Plain HTTP and no security headers
*STRIDE: Information disclosure, Tampering*

There's no TLS configuration and no `Strict-Transport-Security`, `Content-Security-Policy`, `X-Content-Type-Options` or `frame-ancestors` headers. Spring Security adds most of these by default once it's on the classpath.

- **Mitigation:** terminate TLS at the proxy with HSTS, set CSP and the other headers, and check them in CI. *Roadmap #13, #27, #60.*

#### T-03 `ddl-auto=update` in every environment
*STRIDE: Tampering*

Hibernate changes the live schema on startup. A model change can alter or break production tables with no review step and no rollback.

- **Mitigation:** use Flyway or Liquibase migrations, `ddl-auto=validate` outside dev, and a database user without DDL rights for the app.

### 🟢 Low / informational

| ID | Finding | Note |
|---|---|---|
| I-03 | Error messages echo the transaction ID that wasn't found | Harmless with UUIDs, but keep errors generic once IDs carry meaning. |
| R-01 | No structured logging or correlation IDs | Needed for incident response once auth exists. *Roadmap #39.* |
| I-04 | Read replica lag can show stale balances right after a write | Integrity of what's *shown*, not stored. Read your own writes from the primary if that matters. |
| S-02 | ~~No CSRF protection~~ | Fixed in #13: browsers resend Basic credentials on their own, so writes now need a CSRF token (cookie-to-header, SameSite=Strict). |

## 4. Summary and priorities

| # | Fix | Closes | Roadmap |
|---|---|---|---|
| 1 | Repair the broken merges and add a CI build and test gate | T-01 | #15, #17 |
| 2 | ~~Spring Security: authentication, deny by default, security headers~~ (done) | S-01, I-02 | #13 |
| 3 | ~~Turn off the H2 console outside `dev`~~ (done) and move credentials to secrets | E-01 | #13, #58 |
| 4 | ~~Render with `textContent` and add a strict CSP~~ (done) | X-01 | #22 |
| 5 | Upgrade Spring Boot and add dependency scanning | D-01 | #15, #26 |
| 6 | ~~Hash-chained audit log~~ (done), soft deletes and `@Version` | T-02 | #16 |
| 7 | Validation limits and a 400 handler for DB constraint errors | V-01 | n/a |
| 8 | Rate limiting | D-02 | #23 |
| 9 | Cache keys per tenant (before adding multi-user) | I-01 | #75 |
| 10 | Flyway migrations, `ddl-auto=validate` | T-03 | n/a |

## 5. Out of scope / not yet modeled

- Deployment infrastructure (cloud account, network, container runtime). To be modeled with roadmap #60.
- Backup and restore of the database.
- Supply chain beyond Maven dependencies (GitHub Actions, base images).

*Review this model whenever authentication, multi-tenancy or a new deployment target is added.*
