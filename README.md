# BankCore - Banking Transaction & Account Ledger System

[![Java 17](https://img.shields.io/badge/Java-17-orange.svg?style=flat-square&logo=openjdk&logoColor=white)](https://www.oracle.com/java/)
[![Spring Boot 3.3.4](https://img.shields.io/badge/Spring_Boot-3.3.4-brightgreen.svg?style=flat-square&logo=springboot&logoColor=white)](https://spring.io/projects/spring-boot)
[![Spring Data JPA](https://img.shields.io/badge/Spring_Data_JPA-Hibernate_6-blue.svg?style=flat-square)](https://spring.io/projects/spring-data-jpa)
[![MySQL 8](https://img.shields.io/badge/MySQL-8.0-blue.svg?style=flat-square&logo=mysql&logoColor=white)](https://www.mysql.com/)
[![Swagger OpenAPI 3](https://img.shields.io/badge/Swagger-OpenAPI_3.0-green.svg?style=flat-square&logo=swagger)](http://localhost:8080/swagger-ui/index.html)

BankCore is a Java 17 and Spring Boot 3 backend for core account management, deposits, withdrawals, inter-account transfers, audit logging, and monthly statement generation.

I built it to practice handling transactional consistency in financial ledgers—specifically preventing race conditions, deadlocks on concurrent transfers, partial debits, and rounding drift.

## Key Implementation Details

- **Row-level pessimistic locking:** Balance updates use `@Lock(LockModeType.PESSIMISTIC_WRITE)` (`SELECT ... FOR UPDATE`) so concurrent transfers and withdrawals serialize cleanly at the database level instead of failing with optimistic lock exceptions.
- **Deadlock prevention:** Transfers between two accounts always lock the lower primary key first (`min(id)` before `max(id)`), preventing circular lock waits when `A -> B` and `B -> A` run concurrently.
- **Atomic transactions:** Transfers, deposits, and withdrawals run inside `@Transactional(rollbackFor = Exception.class, isolation = Isolation.READ_COMMITTED)`, keeping account balances, ledger entries, and audit records consistent if anything throws.
- **Fixed-scale monetary math:** Monetary inputs are validated to 2 decimal places (`@Digits(integer = 13, fraction = 2)`) and normalized with `BigDecimal` (`RoundingMode.HALF_UP`).
- **Monthly statement reconciliation:** Statements compute opening balance, credits, debits, and closing balance over a half-open `[startOfMonth, startOfNextMonth)` window with deterministic `(createdAt, id)` ordering and historical balance carry-forward for quiet months.

## Architecture

```text
Client / Swagger UI
        |
        v
REST Controllers (@Valid DTOs, GlobalExceptionHandler)
        |
        v
Service Layer (@Transactional READ_COMMITTED)
  |-- Lock ordering: min(id) -> max(id) via SELECT FOR UPDATE
  |-- State & balance checks (ACTIVE status, sufficient funds)
  |-- Ledger insert (transactions) + audit entry (audit_logs)
        |
        v
H2 (dev/test) / MySQL 8 (mysql profile)
```

## Tech Stack

- **Language:** Java 17 (compiled with `--release 17`)
- **Framework:** Spring Boot 3.3.4 (Web, Data JPA, Validation)
- **ORM:** Hibernate 6.5
- **Databases:** H2 (default in-memory dev/test profile) and MySQL 8.0 (`mysql` profile)
- **API Docs:** Springdoc OpenAPI 2.6.0 (Swagger UI)
- **Testing:** JUnit 5, Mockito, MockMvc, and `ExecutorService` concurrency tests
- **Build:** Apache Maven

## Project Structure

```text
src/main/java/com/bankcore/
├── BankCoreApplication.java         # Application entry point
├── config/                          # AppConfig (Clock) & OpenApiConfig (Swagger)
├── controller/                      # REST endpoints (Accounts, Transactions, Statements, Audits)
├── dto/
│   ├── request/                     # Request payloads with Jakarta Validation
│   └── response/                    # API wrapper and response DTOs
├── entity/                          # JPA entities (Account, TransactionRecord, AuditLog)
│   └── enums/                       # AccountType, AccountStatus, TransactionType, TransactionStatus
├── exception/                       # Custom banking exceptions and GlobalExceptionHandler
├── repository/                      # Spring Data JPA repositories
└── service/                         # Service interfaces and implementations
    └── impl/
```

## Running Locally

### Prerequisites

- Java 17+
- Maven 3.9+

### Default Profile (H2 In-Memory)

```bash
mvn spring-boot:run
```

Server starts on `http://localhost:8080`:

- Swagger UI: `http://localhost:8080/swagger-ui/index.html`
- H2 Console: `http://localhost:8080/h2-console` (`jdbc:h2:mem:bankcoredb`, username `sa`, empty password)

### MySQL Profile

1. Create the database:
   ```sql
   CREATE DATABASE bankcoredb;
   ```
2. Set `DB_USERNAME` / `DB_PASSWORD` or update `src/main/resources/application-mysql.properties`.
3. Start with the `mysql` profile:
   ```bash
   mvn spring-boot:run -Dspring-boot.run.profiles=mysql
   ```

### Eclipse IDE / Spring Tool Suite (STS)

1. Import via **File -> Import -> Maven -> Existing Maven Projects** (Eclipse metadata files like `.project`, `.classpath`, `.settings/`, and `*.launch` stay ignored by `.gitignore` so local paths and env vars are never committed).
2. Install the Lombok agent (`lombok-1.18.40.jar`) into Eclipse once if your Eclipse installation does not already include Lombok support, then run **Maven -> Update Project**.
3. Run `BankCoreApplication` as a **Java Application** or **Spring Boot App** (uses H2 by default).
4. If using the `mysql` profile in Eclipse, pass `DB_USERNAME`, `DB_PASSWORD`, and optional `DB_URL` under **Run Configurations -> Environment** rather than editing tracked property files.
5. If running JUnit tests inside Eclipse on JDK 21+, add `-XX:+EnableDynamicAgentLoading` to VM arguments in the JUnit Run Configuration.

## REST API Reference

### Accounts (`/api/v1/accounts`)

- `POST /api/v1/accounts` — Open a new `SAVINGS` or `CURRENT` account:
  ```json
  {
    "accountHolderName": "Suraj Karande",
    "email": "suraj@bankcore.com",
    "phoneNumber": "+910000000000",
    "accountType": "SAVINGS",
    "initialDeposit": 5000.00,
    "createdBy": "admin_user"
  }
  ```
- `GET /api/v1/accounts/{accountNumber}` — Fetch account details by account number.
- `GET /api/v1/accounts?page=0&size=10&sortBy=createdAt&direction=desc` — Paginated account list (`size` clamped to `1..100`, `sortBy` whitelisted).

### Transactions (`/api/v1/transactions`)

- `POST /api/v1/transactions/transfer` — Transfer funds between two active accounts:
  ```json
  {
    "sourceAccountNumber": "AC1000000001",
    "destinationAccountNumber": "AC1000000002",
    "amount": 1500.00,
    "description": "Monthly rent payment",
    "initiatedBy": "web_portal"
  }
  ```
- `POST /api/v1/transactions/deposit` — Deposit funds:
  ```json
  {
    "accountNumber": "AC1000000001",
    "amount": 2000.00,
    "description": "Branch cash deposit",
    "initiatedBy": "teller_01"
  }
  ```
- `POST /api/v1/transactions/withdraw` — Withdraw funds:
  ```json
  {
    "accountNumber": "AC1000000001",
    "amount": 500.00,
    "description": "ATM withdrawal",
    "initiatedBy": "atm_pune_01"
  }
  ```
- `GET /api/v1/transactions/{reference}` — Look up a transaction by reference (`TXN-...`).
- `GET /api/v1/transactions/account/{accountNumber}` — Recent transactions for an account.

### Statements (`/api/v1/statements`)

- `GET /api/v1/statements/{accountNumber}?year=2026&month=10` — Generate a reconciled monthly statement (`openingBalance + totalCredits - totalDebits == closingBalance`).

### Audit Logs (`/api/v1/audit-logs`)

- `GET /api/v1/audit-logs` — All audit entries (newest first).
- `GET /api/v1/audit-logs/actor/{actor}` — Filter audit entries by actor.
- `GET /api/v1/audit-logs/entity/{entityName}/{entityId}` — Filter audit entries by entity type and ID.

## Tests

```bash
mvn test
```

Test coverage across `src/test/java/com/bankcore`:

- `BankCoreConcurrencyTest` — Multi-threaded one-way (`A -> B`) and bidirectional (`A <-> B`) transfer stress tests verifying pessimistic locking and deadlock prevention.
- `TransactionServiceTest` — Transfers, deposits, withdrawals, insufficient funds rollback, suspended account checks, and reference lookups.
- `AccountServiceTest` — Account creation, initial deposit ledger entry, duplicate email rejection, and lookups.
- `StatementServiceTest` — Monthly statement reconciliation, empty-month carry-forward, pre-creation months, and date validation.
- `AuditServiceTest` — Actor/IP normalization and audit log queries.
- `ControllerValidationTest` — Request validation, `sortBy` whitelist, missing query params, `404` mapping, and `500` error masking.

## Author

**Suraj Daryappa Karande**
- Email: [surajdkarande6396@gmail.com](mailto:surajdkarande6396@gmail.com)
- LinkedIn: [linkedin.com/in/surajk0001](https://www.linkedin.com/in/surajk0001)
- GitHub: [github.com/SurajKarande01](https://github.com/SurajKarande01)
- Portfolio: [suraj-karande-portfolio.vercel.app](https://suraj-karande-portfolio.vercel.app/)
