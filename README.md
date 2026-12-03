# CarePlus HMS — CMD hardening preview (v1.1)

A single-branch, outpatient clinic / small hospital administration prototype. Core Java, JDBC, PostgreSQL and Maven. No graphical UI. This is a development preview for synthetic data, NOT a certified or production-ready hospital system. Original project is unchanged.

## Fresh test installation (macOS)

Use Java 17+ (21 recommended), Maven and PostgreSQL 16. Do NOT point this preview at an existing database with patient data. The schema is for new databases, not an in-place migration. `psql` and `pg_dump` must be on PATH. Example Homebrew commands:

```sh
brew install openjdk@21 maven postgresql@16
brew services start postgresql@16
export PATH="$(brew --prefix postgresql@16)/bin:$PATH"
export JAVA_HOME="$(brew --prefix openjdk@21)/libexec/openjdk.jdk/Contents/Home"
java -version
mvn -version
psql --version
```

Create a **new** database and a dedicated development user. Use an administrative PostgreSQL account (on Homebrew this is usually your macOS username). Commands below assume a fresh installation, and will fail rather than silently reuse an existing database/role. If your installation uses `postgres`, add `-U postgres` to the administrative commands.

```sh
createuser --pwprompt hms_demo_app
createdb -O hms_demo_app hms_cmd_preview
psql -v ON_ERROR_STOP=1 -1 -d hms_cmd_preview -f src/main/resources/db/schema.sql -f src/main/resources/db/seed.sql -U hms_demo_app -h localhost -W
export HMS_DB_URL=jdbc:postgresql://localhost:5432/hms_cmd_preview
export HMS_DB_USERNAME=hms_demo_app
# Enter the same new database password; in zsh use read -s 'HMS_DB_PASSWORD?Database password: '
# In bash:
read -rs -p 'Database password: ' HMS_DB_PASSWORD; echo
export HMS_DB_PASSWORD
export HMS_CLINIC_DEMO=true
mvn clean test
mvn compile exec:java
```

On the default macOS zsh, use `read -s 'HMS_DB_PASSWORD?Database password: '; echo` instead of the bash read command. You can also set the environment variables through your IDE. Do not commit or paste your actual password. The config has no payment destination: QR generation is disabled until an authorized merchant UPI ID is configured. Keep it disabled during tests.

Demo accounts: `admin`, `reception`, `drsharma`, `pharmacy`, `billing`, all with password `admin123`. **Demo mode is explicitly required; synthetic data only.** The existing bcrypt hash was independently checked with htpasswd. Never enable demo mode with real records. No real database dumps, receipts or reports are included.

## Test commands and status

- `./tests/offline/run.sh`: 20 dependency-free billing-rule checks; executed and passed in the review environment (see OFFLINE_TEST_RESULTS.txt).
- `mvn clean test`: original JUnit tests plus compiled source; not run here (Maven and dependency downloads unavailable).
- Database concurrency test is opt-in because it truncates tables. Create an entirely separate empty `hms_test_db`, owned by the same demo role, apply schema + seed to that database, then run `HMS_RUN_DB_TESTS=true mvn test`. This integration test switches to `jdbc:postgresql://localhost:5432/hms_test_db`. Never use a real database under that name. Do not run against any shared data.
- See BUSINESS_REVIEW.md for test matrix and remaining work.

## Architecture

`ConsoleMenu` -> `service` -> `repository` -> JDBC/HikariCP -> PostgreSQL. Billing and discharge keep related writes inside transactions; follow-up payments lock the invoice row. The graphical UI should later call the same business logic via a secured application/API layer, not directly connect to a database.

The prototype uses branch 1 only; do not add other branches. Several old APIs still assume branch 1. No claim of tenant isolation or production access control is made. Staff login uses bcrypt; demo accounts blocked by default. Real deployment requires audited staff provisioning, password reset/rotation, session control, user-specific permissions, privacy review, operational monitoring, protected backups and clinical review.
