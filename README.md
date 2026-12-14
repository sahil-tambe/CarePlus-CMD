# CarePlus HMS

**CarePlus Hospital Management System · CMD v1.1**

CarePlus HMS is a terminal application for running the day-to-day workflows of a single clinic or hospital branch. It connects patient registration, outpatient visits, electronic medical records, laboratory work, pharmacy, inpatient admissions, billing, and operating expenses in a shared PostgreSQL database. Staff sign in with individual accounts and work through menus tailored to their roles.

The terminal identifies the application as **v1.1**. Maven builds the `1.0.0` artifact, and the Phase 21 release notes label the packaged build `v1.0.0-RC1`. The release is a **controlled-pilot candidate**. Use synthetic records for local development, training, and demonstrations. Live use requires the site's pilot acceptance and operational reviews. [Release notes](docs/RELEASE_NOTES.md) · [Pilot acceptance checklist](docs/HOSPITAL_PILOT_ACCEPTANCE_CHECKLIST.md)

## Table of contents

- [Features](#features)
- [Roles and menus](#roles-and-menus)
- [Architecture](#architecture)
- [How the system works](#how-the-system-works)
- [Database design](#database-design)
- [Technology stack](#technology-stack)
- [Quick start with synthetic data](#quick-start-with-synthetic-data)
- [Configuration](#configuration)
- [Build and deployment](#build-and-deployment)
- [Testing](#testing)
- [Security, logs, and recovery](#security-logs-and-recovery)
- [Repository layout](#repository-layout)
- [Troubleshooting](#troubleshooting)
- [Current limitations](#current-limitations)
- [Future scope](#future-scope)
- [Documentation and licensing](#documentation-and-licensing)

## Features

| Module | What staff can do |
| --- | --- |
| Patient management | Register patients with a unique health ID (UHID), capture optional ABHA and referral details, search by UHID, name, phone, or ABHA, and review patient profiles, history, and status. |
| Doctors and outpatient care | Maintain departments, doctor profiles, schedules, and leave. Book available slots, assign queue tokens, and track appointments through check-in and consultation. |
| Clinical records | Open encounters, record allergies and vital signs, sign or amend notes, finalize prescriptions, attach clinical documents, and prepare medical discharge summaries. |
| Laboratory | Maintain test catalogs, create orders, collect and receive specimens, record results, and verify and release reports under separate permissions. |
| Billing and cashier shifts | Bill consultation, service, pharmacy, and inpatient charges. Record split or partial payments, collect outstanding balances, close and reconcile cashier shifts, and generate PDF receipts. |
| Financial approvals | Route qualifying discounts and refunds through a requester and a separate approver. Execute approved adjustments and track refunds and credit notes. |
| Pharmacy and procurement | Maintain medicines and suppliers, raise purchase orders, receive goods into batches, dispense by first-expiry-first-out (FEFO), track stock movements and returns, and review low-stock and expiry alerts. |
| Inpatient care | Manage wards, rooms, bed availability and reservations, admissions, transfers, charges, advances, clinical discharge authorization, and administrative discharge and billing. |
| Expenses and management reporting | Record operational expenses, approvals and payments, maintain compensation records and budgets, and review cash flow, profitability, budget variance, and cross-module reconciliation. Export supported reports as CSV or PDF. |
| Staff and operations | Provision staff, manage account state and roles, review security audits, monitor logs, and run database backups. |

## Roles and menus

Menu codes are shared across roles. The terminal displays available actions for the signed-in user, and services check permissions for individual operations. The table shows common responsibilities. Consult the permission policy for the full mapping. [RolePermissionPolicy.java](src/main/java/com/hms/security/RolePermissionPolicy.java) · [User manual](docs/USER_MANUAL.md)

| Role | Typical menus and responsibilities |
| --- | --- |
| `ADMIN` | `[16]` staff management, `[17]` security audit, `[19]` doctors and departments, `[22]` financial approvals, `[27]` owner dashboard, `[28]` expenses and budgets. Clinical signing, prescribing, and lab verification are outside this role. |
| `RECEPTION` | `[1]`–`[5]` patient registration, search, booking, and OPD queue, `[18]` patient profiles and history, and permitted inpatient actions in `[24]`. |
| `DOCTOR` | `[20]` doctor dashboard, `[25]` encounters, notes, and prescriptions, `[26]` laboratory orders, and clinical discharge authorization. |
| `BILLING` | `[21]` invoices, payments, and cashier shifts, `[22]` financial requests and execution, `[24]` inpatient financial and discharge actions, `[28]` operational expenses. |
| `PHARMACIST` | `[23]` medicines, procurement, batch stock, dispensing, and returns, plus pharmacy billing. |
| `NURSE` | `[24]` inpatient lookup, `[25]` vitals and allergies, `[26]` specimen collection. |
| `LAB_TECHNICIAN` | `[26]` specimen handling and result entry. |
| `LAB_VERIFIER` | `[26]` result verification and report release. |

`[15]` opens Change My Password. `[0]` exits the signed-in menu. Enter `exit` at the login prompt to close the application.

## Architecture

The application is a layered Java program. `Main` loads configuration, checks database connectivity, starts the scheduler, and hands control to `ConsoleMenu`. Menu handlers collect input and delegate to domain services. Services apply authorization and business rules. Repositories execute SQL using pooled JDBC connections.

```mermaid
flowchart LR
    Staff[Hospital staff] --> Terminal[ConsoleMenu]
    Main[Main] --> Terminal
    Main --> Config[DatabaseConfig]
    Main --> Scheduler[AutomationScheduler]
    Terminal --> Services[Domain services]
    Services --> Auth[Authentication and role policy]
    Services --> Repo[Repositories]
    Auth --> Repo
    Repo --> Pool[HikariCP and JDBC]
    Config --> Pool
    Pool --> DB[(PostgreSQL)]
    Services --> Docs[Clinical file storage]
    Terminal --> Export[PDF and CSV generation]
    Export --> Files[Receipts and reports]
    Scheduler --> Repo
    Scheduler --> Dump[pg_dump and SHA-256 manifest]
    Dump --> DB
    Dump --> Backups[Local SQL backups]
```

The layers are organized under `com.hms`. `model` represents domain entities and report summaries, `security` defines permissions and policies, and `exception` contains errors such as `ValidationException` and `ResourceNotFoundException`. Related writes use transactions in workflows such as payment and inpatient discharge. Invoice row locking protects the balance when follow-up payments are recorded concurrently. Pharmacy inventory uses batch-level allocation and stock movement records.

## How the system works

### Patient journey

```mermaid
flowchart TD
    Register[Register or find patient by UHID] --> Route{Care pathway}
    Route -->|Outpatient| Book[Book doctor slot and assign queue token]
    Book --> Visit[Check in and consult]
    Route -->|Inpatient| Admit[Allocate bed and admit patient]
    Admit --> Stay[Record transfers, charges, and advances as needed]
    Visit --> Encounter[Clinical encounter and notes]
    Stay --> Encounter
    Encounter -->|If ordered| Lab[Specimen collection, result entry, verification, and release]
    Encounter -->|If prescribed| Rx[Finalize prescription and dispense eligible batches by FEFO]
    Visit --> OPDBill[Create consultation or service invoice]
    Stay --> ClinicalDischarge[Doctor authorizes clinical discharge]
    ClinicalDischarge --> IPDBill[Finalize inpatient bill and process administrative discharge]
    OPDBill --> Pay[Record payment and generate receipt]
    IPDBill --> Pay
    Pay -->|Balance remains| Due[Collect outstanding payment later]
```

The diagram shows how the modules connect. Billing, clinical entry, lab work, and pharmacy have their own menus and can be performed by different staff members during the same visit.

### Billing and reconciliation

1. A billing operator selects the patient and applicable charges. Billing rules validate line items, adjustments, and payment totals using `BigDecimal`.
2. The operator can record multiple payment methods on the same invoice or collect only part of the balance. Later payments use the existing invoice. Receipts reflect what was recorded and what remains due.
3. A qualifying refund or discount goes through a financial request. A separate checker reviews it, and an authorized operator executes the approved adjustment. The cashier shift and management reports provide views for reviewing collections and exceptions.
4. An eligible outstanding-balance receipt can contain a UPI QR when an authorized payee is configured. Payment confirmation in CarePlus is manual. Leave `hospital.upiId` blank in the demo.

### Laboratory and pharmacy handoffs

- **Laboratory.** The doctor orders tests. Collection, specimen receipt or rejection, and result entry are tracked as separate actions. A verifier reviews the result before report release.
- **Pharmacy.** Receiving stock creates or updates batch inventory. When a prescription is dispensed, eligible batches with the earliest expiry are allocated first. Stock movements and invoice batch allocations preserve the link between the quantity dispensed and the batches used.
- **Inpatient discharge.** Bed allocation and transfers leave an occupancy history. The doctor authorizes clinical discharge, and authorized administrative staff handle final billing, discharge processing, and subsequent bed operations.

## Database design

The following entity-relationship diagram shows selected foreign keys. The SQL defines the complete set of tables, nullable links, uniqueness rules, indexes, and constraints. [Database schema guide](docs/DATABASE_SCHEMA.md) · [Base schema](src/main/resources/db/schema.sql) · [Versioned migrations](src/main/resources/db/migrations)

```mermaid
erDiagram
    BRANCHES ||--o{ USERS : has
    BRANCHES ||--o{ PATIENTS : registers
    PATIENTS ||--o{ APPOINTMENTS : books
    DOCTORS ||--o{ APPOINTMENTS : sees
    PATIENTS ||--o{ IPD_ADMISSIONS : has
    WARDS ||--o{ ROOMS : contains
    ROOMS o|--o{ BEDS : contains
    PATIENTS ||--o{ CLINICAL_ENCOUNTERS : has
    CLINICAL_ENCOUNTERS ||--o{ CLINICAL_NOTES : contains
    CLINICAL_ENCOUNTERS o|--o{ PRESCRIPTIONS : links
    PRESCRIPTIONS ||--o{ PRESCRIPTION_ITEMS : contains
    PATIENTS ||--o{ LAB_ORDERS : has
    LAB_ORDERS ||--o{ LAB_ORDER_ITEMS : contains
    LAB_ORDER_ITEMS ||--o{ LAB_RESULTS : records
    PATIENTS ||--o{ INVOICES : receives
    APPOINTMENTS o|--o{ INVOICES : links
    IPD_ADMISSIONS o|--o| INVOICES : finalizes
    INVOICES ||--o{ INVOICE_ITEMS : contains
    INVOICES ||--o{ PAYMENTS : receives
    CASHIER_SHIFTS o|--o{ PAYMENTS : groups
    MEDICINES ||--o{ MEDICINE_BATCHES : has
    MEDICINE_BATCHES ||--o{ INVOICE_BATCH_ALLOCATIONS : supplies
    INVOICE_ITEMS ||--o{ INVOICE_BATCH_ALLOCATIONS : allocates
    HOSPITAL_EXPENSES ||--o{ EXPENSE_PAYMENTS : receives
```

The base schema provides patients, staff, appointments, admissions, billing, and audit tables. The versioned scripts add persistent login attempts, patient and scheduling extensions, financial approvals, batch inventory, ward and bed management, clinical records, laboratory operations, expenses, and ledger protections. A fresh database needs the base scripts and the versioned migrations before the application is started.

## Technology stack

| Technology | Use |
| --- | --- |
| Java 17 target and Maven | Terminal application, build, dependency management, and packaging. The source and demo walkthrough were verified on macOS with JDK 25. |
| PostgreSQL 16, JDBC driver and HikariCP | Relational data, transactions, SQL access, and connection pooling. |
| jBCrypt | Staff password hashing and verification. |
| OpenPDF, ZXing and OpenCSV | PDF generation, optional UPI QR codes, and CSV exports. |
| SLF4J and Logback | Rolling application, error, and automation logs. |
| JUnit Jupiter and Maven Surefire | Unit and opt-in PostgreSQL integration tests. |
| PostgreSQL command-line tools | Schema installation, readiness checks, backups, and restore. |

## Quick start with synthetic data

Run these steps from the repository root in an **interactive Bash or Zsh terminal** on macOS or Linux. Install a JDK (17 or later), Maven, and PostgreSQL 16. Start PostgreSQL and ensure `psql`, `createuser`, `createdb`, `pg_isready`, and `pg_dump` are on `PATH`.

```sh
java -version
mvn -version
psql --version
pg_isready -h localhost -p 5432
```

### 1. Create a fresh database

Run the database setup commands as your PostgreSQL administrator. On a fresh local Homebrew install this is typically your macOS user. If your database administrator is `postgres`, set `PGUSER=postgres` for this step. The SQL migrations refer to `careplus_app` by name. Use a fresh `hms_cmd_manual` database reserved for synthetic data.

```sh
createuser --pwprompt careplus_app
createdb hms_cmd_manual
```

If `careplus_app` already exists on your development server, keep its current password and create only the fresh database. Use the same administrator to apply the schema. The following block stops on the first error.

```sh
(
  set -e
  psql -X -v ON_ERROR_STOP=1 -1 -d hms_cmd_manual \
    -f src/main/resources/db/schema.sql \
    -f src/main/resources/db/seed.sql \
    -f dist/careplus/migrations/02_security_audit_logs.sql

  for migration in src/main/resources/db/migrations/V*.sql; do
    psql -X -v ON_ERROR_STOP=1 -1 -d hms_cmd_manual -f "$migration"
  done

  psql -X -v ON_ERROR_STOP=1 -1 -d hms_cmd_manual <<'SQL'
GRANT USAGE ON SCHEMA public TO careplus_app;
GRANT SELECT, INSERT, UPDATE ON ALL TABLES IN SCHEMA public TO careplus_app;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO careplus_app;
GRANT DELETE ON login_attempts TO careplus_app;
REVOKE UPDATE, DELETE, TRUNCATE ON
    stock_movements, prescription_dispense_logs, audit_logs, security_audit_logs,
    expense_payments, supplier_payments, invoice_batch_allocations
FROM careplus_app;
SQL
)
```

### 2. Configure and seed the demo

Copy the example if `config/application.properties` is absent. Supply the `careplus_app` database password through a local, protected configuration file or the environment. The example below reads it without displaying it. Leave the UPI payee blank.

```sh
mkdir -p config
if [ ! -f config/application.properties ]; then
  cp src/main/resources/application.properties.example config/application.properties
fi
chmod 600 config/application.properties

export HMS_DB_URL=jdbc:postgresql://localhost:5432/hms_cmd_manual
export HMS_DB_USERNAME=careplus_app
export HMS_APP_PROFILE=dev
export HMS_CLINIC_DEMO=true
printf 'PostgreSQL password for careplus_app: '
IFS= read -rs HMS_DB_PASSWORD
printf '\n'
export HMS_DB_PASSWORD

./seed-demo.sh
mvn compile exec:java -Dexec.args=--health-check
mvn compile exec:java
```

`./seed-demo.sh` adds synthetic records across the modules and writes credentials for newly created staff to the Git-ignored `config/demo_credentials.txt`. The baseline accounts `admin`, `reception`, `drsharma`, `pharmacy`, and `billing` use `admin123` on a fresh database initialized with `seed.sql`. The seeder preserves the passwords of existing users. Keep the credentials file local and use demo accounts only with synthetic records. [Demo data dictionary](docs/DEMO_DATA_DICTIONARY.md)

On the standard local setup, `./start.sh` is a shortcut that prompts for the database password. It selects `localhost:5432/hms_cmd_manual`, the `careplus_app` database role, and demo mode. Use the Maven command above when you need a configurable database URL.

### 3. Walk through a visit

1. Sign in as `reception`. Use `[18]` to find a seeded patient by name or UHID, then `[3]` to book a visit with an available doctor. View the day's queue in `[4]`.
2. Sign in as the doctor assigned to the visit. Review the dashboard in `[20]` and open the clinical workflow in `[25]`. Use `[26]` to create a laboratory order if the scenario calls for one.
3. Sign in as `billing`. Open a cashier shift in `[21]`, create the consultation bill, and record a payment. Review the resulting PDF in `receipts/` and try an outstanding balance on a synthetic invoice.
4. Sign in as `admin` and review operational and financial summaries in `[27]`. Use IDs returned by your own database when following the other demo scenarios. [Practical demonstration guide](docs/PRACTICAL_DEMONSTRATION_GUIDE.md)

## Configuration

`DatabaseConfig` checks `-Dhms.config` first, followed by `HMS_CONFIG_FILE`. Without either setting, it looks for `config/application.properties` and then `application.properties` in the working directory. It can fall back to classpath `application.properties`. Environment overrides are applied after loading a file. Relative output paths are resolved from the process working directory. [Configuration template](src/main/resources/application.properties.example)

| Properties | Environment override or example | Purpose |
| --- | --- | --- |
| `db.url`, `db.username`, `db.password` | `HMS_DB_URL`, `HMS_DB_USERNAME`, `HMS_DB_PASSWORD` | JDBC connection and restricted app-role credentials. |
| `app.profile`, `clinic.demo`, `clinic.plan` | `HMS_APP_PROFILE`, `HMS_CLINIC_DEMO`, `HMS_CLINIC_PLAN` | Application profile, synthetic demo mode, and configured clinic plan. `prod` requires a DB password and rejects demo mode. |
| `hospital.name`, `hospital.branch`, `hospital.address`, `hospital.phone`, `hospital.regNo` | Set in the properties file | Clinic identity used in menus and generated documents. |
| `hospital.timezone`, `hospital.currency`, `hospital.financialYear`, `hospital.upiId` | `Asia/Kolkata`, `INR`, configured financial year, blank UPI payee for the demo | Site settings. Payment logic assumes INR. |
| `db.pool.maxSize`, `db.pool.minIdle`, `db.pool.connectionTimeoutMs` | `10`, `2`, `5000` milliseconds | HikariCP pool capacity, idle connections, and connection wait timeout. |
| `backup.dir`, `backup.retention.days` | `backups`, `30` days | Backup location and retention. |
| `report.dir`, `receipt.dir`, `clinical.docs.dir` | `reports`, `receipts`, `clinical_documents` | Report exports, billing documents, and clinical attachments. |
| `log.dir` | `logs` | Application-side path for directory checks and permissions. Logback reads `hms.log.dir` separately. Set both if relocating logs. |

## Build and deployment

| Task | Command |
| --- | --- |
| Compile | `mvn compile` or `make build` |
| Run from source | `mvn compile exec:java` or `make run` |
| Run tests | `mvn test` or `make test` |
| Build JAR | `mvn package` or `make package` |
| Build JAR and stage runtime libraries | `mvn package dependency:copy-dependencies -DincludeScope=runtime -DoutputDirectory=target/lib` |
| Run packaged classes from the repo root on macOS or Linux | `java -cp 'target/hospital-management-system-1.0.0.jar:target/lib/*' com.hms.Main` |

The distribution layout in `dist/careplus/` uses `careplus-hms-1.0.0.jar`, `lib/`, external configuration, ordered migrations, and launcher scripts. If you have a source checkout without bundled JARs, build the application and copy the Maven JAR to the distribution filename and the runtime JARs into `dist/careplus/lib/`.

For a controlled pilot, use a clean site database with DBA-owned schema objects, the restricted `careplus_app` role, the distribution migrations, and `app.profile=prod` with `clinic.demo=false`. Use the fresh branch bootstrap included in the distribution. Omit `seed.sql` and `seed-demo.sh` for this path. Complete the installation guide before running the helpers below. [Installation guide](docs/INSTALLATION_GUIDE.md) · [Administrator manual](docs/ADMINISTRATOR_MANUAL.md)

```sh
./dist/careplus/health-check.sh
./dist/careplus/bootstrap-admin.sh
./dist/careplus/start-careplus.sh
```

The health check validates configuration, DB connectivity, and output-directory writability. Confirm migration completion during database setup. The bootstrap helper creates the first administrator with a strong password and skips creation if an active administrator already exists. A Windows launcher is included. Windows and Java 17 runtime acceptance on the intended host remain verification items.

## Testing

```sh
mvn test
./tests/offline/run.sh
```

- **Maven suite.** JUnit covers authorization, password and staff policies, patient and doctor workflows, billing and refunds, pharmacy, IPD, laboratory, expenses, and release hardening. The database-backed tests are skipped by default. If a configuration test reports missing database settings, copy the example as shown in the quick start or supply the `HMS_DB_*` variables.
- **Offline smoke checks.** The shell script checks billing invariants using `javac` and `java`. It requires neither Maven dependencies nor PostgreSQL.
- **Database integration suite.** Use a disposable `hms_cmd_test` database with the schema, migrations, permissions, and synthetic fixtures expected by the selected test class. Some tests truncate tables or reset records. Supply `HMS_TEST_DB_URL`, `HMS_DB_USERNAME`, `HMS_DB_PASSWORD`, `HMS_TEST_ADMIN_USER`, and `HMS_TEST_ADMIN_PASSWORD` before setting `HMS_RUN_DB_TESTS=true`. Set `HMS_DB_URL` to the same disposable database so the initial application pool points there. For example, after provisioning the database and setting both sets of credentials, run the concurrency suite as follows. [Integration test sources](src/test/java/com/hms/integration) · [Requirement test matrix](docs/REQUIREMENT_TEST_MATRIX.md)

```sh
export HMS_TEST_DB_URL=jdbc:postgresql://localhost:5432/hms_cmd_test
export HMS_DB_URL="$HMS_TEST_DB_URL"
HMS_RUN_DB_TESTS=true mvn -Dtest=CarePlusConcurrencyIntegrationTest test
```

## Security, logs, and recovery

- **Authentication and access.** BCrypt password hashing, persistent login-attempt tracking, staff account status, and session versions support access control. Administrative workflows and restricted clinical actions use separate permissions. Financial approvals and lab result verification enforce separation within those workflows.
- **Audit and ledgers.** Security and business audit records are stored in PostgreSQL. The `V21_1` migration and deployment grants restrict modifications to designated ledger and audit tables for the application database role. [Security and privacy guide](docs/SECURITY_AND_PRIVACY_GUIDE.md)
- **Logs.** The default Logback setup writes rolling `logs/application.log`, `logs/error.log`, and `logs/automation.log`. The console focuses on menus and operator-facing messages.
- **Scheduled jobs.** While the application is running, the scheduler checks pharmacy inventory alerts every 12 hours and runs `pg_dump` every 24 hours, after short initial delays. Authorized staff can trigger actions manually through `[11]`. Successful SQL dumps have a SHA-256 manifest, and old dumps are pruned according to `backup.retention.days`.
- **Recovery.** A full recovery needs a database dump plus clinical attachments, relevant receipts and reports, and protected site configuration. Use an isolated restore target, verify the dump checksum, and check that file references resolve before returning the system to use. The checksum verifies file integrity, while encryption and off-host storage are separate site responsibilities. [Backup and disaster recovery guide](docs/BACKUP_AND_DISASTER_RECOVERY.md)

## Repository layout

```text
CarePlus-CMD/
├── pom.xml                         Maven build and dependencies
├── Makefile                        Common Maven tasks
├── start.sh                        Launcher for the standard demo database
├── seed-demo.sh                     Synthetic data loader
├── config/                         External configuration and local demo credentials
├── dist/careplus/                  Distribution launchers and SQL install scripts
├── docs/                           User, administrator, release, and phase guides
├── src/main/java/com/hms/
│   ├── Main.java                   Application entry point and maintenance flags
│   ├── config/                     Configuration and database pool
│   ├── demo/                       Synthetic data seeder
│   ├── exception/                  Domain and infrastructure exceptions
│   ├── model/                      Entities and report summaries
│   ├── repository/                 JDBC queries and persistence
│   ├── security/                   Roles, permissions, and account policies
│   ├── service/                    Business workflows and automation
│   ├── ui/                         Terminal menus and input handling
│   └── util/                       PDF, CSV, and UPI QR utilities
├── src/main/resources/             Logback config, schema, seed, and migrations
├── src/test/java/com/hms/          JUnit and PostgreSQL integration tests
└── tests/offline/                  Dependency-free billing smoke checks
```

## Troubleshooting

| Symptom | What to check |
| --- | --- |
| PostgreSQL connection fails | Check `pg_isready`, host and port in `HMS_DB_URL`, and authentication for `careplus_app` using `psql` over the same host and port. |
| A table or column is missing at login or in a submenu | Confirm the JDBC URL and check that the base scripts and all versioned migrations completed successfully on that database. |
| The seeder rejects the target | The demo seeder requires demo mode, a profile other than `prod`, and a database named `hms_cmd_manual` or containing `hms_cmd_test`. |
| Login prompt fails or reports `/dev/tty` | Start the app from an interactive terminal. Redirected input and some IDE consoles cannot provide hidden password input. |
| A menu option is absent | Check the signed-in role, the permission for the action, and any workflow prerequisites. Some actions appear inside module submenus. |
| PDF or CSV generation fails | Check the configured output directory, file permissions, and `logs/error.log`. A blank UPI setting leaves QR generation disabled. |
| Backup fails | Check that `pg_dump` is on `PATH`, the backup directory is writable, and `logs/automation.log` shows the expected database connection. |

[Additional troubleshooting](docs/TROUBLESHOOTING_GUIDE.md)

## Current limitations

- The implementation assumes branch `1`. Multi-branch isolation and branch-aware reporting still require design and testing.
- The supported interface is the interactive CMD application. A graphical client, HTTP API, patient portal, and external integration platform are roadmap work.
- UPI receipts can encode payment instructions. Operators record and reconcile the payment in CarePlus.
- The scheduler depends on an active application process, and SQL backups cover the database contents. Attached files require their own backup coverage.
- The distribution has pending target-host and dependency verification items. Review the pilot checklist before introducing real patient data. [Release notes](docs/RELEASE_NOTES.md)

## Future scope

| Priority | Proposal | What it would enable |
| --- | --- | --- |
| 1. Pilot readiness | Test on supported Java runtimes and target operating systems, automate the build and PostgreSQL smoke tests, add dependency scanning, and conduct clinical workflow and restore drills. | Repeatable releases and evidence for controlled deployment. |
| 2. API and graphical client | Expose selected services behind an authenticated API. Add browser-based reception, clinical, pharmacy, lab, and billing workspaces with server-side permissions. | Multi-workstation use and a clearer experience for each staff role. [UI architecture proposal](docs/UI_INTEGRATION_ARCHITECTURE.md) |
| 3. Reliable operations | Move backup and alert jobs into a supervised process, add central monitoring, and implement coordinated, encrypted backups for database and file data. | Jobs that run independently of staff sessions, earlier failure detection, and more predictable recovery. |
| 4. Multi-branch support | Carry an explicit branch context through services, queries, and reports. Define branch-aware uniqueness and access rules, then test cross-branch data isolation. | A shared deployment for multiple sites with deliberate data access boundaries. |
| 5. Interoperability and patient services | Evaluate HL7 FHIR and consent-based ABDM integration where applicable. Explore laboratory interfaces, payment reconciliation, and patient access to appointments and verified documents. | Less duplicate entry and a traceable exchange of records with approved services. |
| 6. Financial and operational depth | Extend cost-center reporting, receivables aging, insurer workflows, purchasing forecasts, and utilization dashboards. | Better visibility into cash collections, departmental costs, stock demand, and bed utilization. |

## Documentation and licensing

| Audience | Where to start |
| --- | --- |
| Staff and instructors | [User manual](docs/USER_MANUAL.md), [practical demonstration guide](docs/PRACTICAL_DEMONSTRATION_GUIDE.md), [synthetic data dictionary](docs/DEMO_DATA_DICTIONARY.md) |
| Site administrators | [Installation](docs/INSTALLATION_GUIDE.md), [administrator manual](docs/ADMINISTRATOR_MANUAL.md), [security and privacy](docs/SECURITY_AND_PRIVACY_GUIDE.md), [backup and disaster recovery](docs/BACKUP_AND_DISASTER_RECOVERY.md) |
| Developers and reviewers | [Development progress](docs/DEVELOPMENT_PROGRESS.md), [database schema](docs/DATABASE_SCHEMA.md), [role matrix](docs/ROLE_PERMISSION_MATRIX.md), [financial metric definitions](docs/CARELPLUS_FINANCIAL_METRIC_DEFINITIONS.md), [requirement test matrix](docs/REQUIREMENT_TEST_MATRIX.md) |
| Release and pilot teams | [Release notes](docs/RELEASE_NOTES.md), [Phase 21 hardening report](docs/PHASE_21_PRODUCTION_HARDENING_REPORT.md), [pilot acceptance checklist](docs/HOSPITAL_PILOT_ACCEPTANCE_CHECKLIST.md) |

Third-party dependency notices are listed in the distribution. The repository currently has no project-wide license file. [Third-party licenses](dist/careplus/LICENSES.txt)
