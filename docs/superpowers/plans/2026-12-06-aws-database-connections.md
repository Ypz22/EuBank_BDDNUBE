# AWS Database Connections Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [x]`) syntax for tracking.

**Goal:** Connect Java SOAP/REST to one AWS MySQL database and .NET SOAP/REST to one AWS SQL Server database using local `.env.aws` credentials.

**Architecture:** A root `.env.aws.example` documents the MySQL and SQL Server values; the real root `.env.aws` is ignored by Git. A dot-sourced PowerShell loader validates and maps those values into the environment variables already consumed by the Java and .NET servers. Java JDBC gains a configurable TLS mode while retaining local defaults.

**Tech Stack:** PowerShell, Java 21, Maven, MySQL Connector/J, .NET 10, Microsoft.Data.SqlClient, AWS RDS MySQL and SQL Server.

**Spec:** `docs/superpowers/specs/2026-12-06-aws-database-connections-design.md`

## Global Constraints

- Share one MySQL database between Java SOAP and REST; share one SQL Server database between .NET SOAP and REST.
- Keep real passwords in the ignored `.env.aws`; version only `.env.aws.example`.
- Preserve local development defaults and current SOAP/REST contracts and banking logic.
- Use `DB_SSL_MODE=REQUIRED` for AWS MySQL connections and encrypted SQL Server connections with certificate validation.
- Ensure the shared MySQL schema includes `Movimiento.id_movimiento` for REST Java.
- Limit AWS security-group ingress to the user's public IP and database port when connecting from the user's PC.

## Review Focus

- Missing or blank required host, database, username, or password: the loader must stop with the missing key named and set no partial connection configuration.
- `.env.aws` values containing spaces, `#`, `=`, semicolons, or quotes: parsing and SQL Server connection-string construction must preserve their value.
- Invalid MySQL SSL mode: Java connection configuration must reject unsupported modes before producing a JDBC URL.
- A connection string with no TLS validation: the generated AWS SQL Server string must contain `Encrypt=True` and `TrustServerCertificate=False`.
- An existing MySQL schema without `id_movimiento`: documentation must name the one-time migration and the fresh-install schema that already contains the column.

---

### Task 1: Shared AWS environment file and loader

**Files:**
- Create: `.env.aws.example`
- Create: `Import-AwsDbEnv.ps1`
- Create: `tests/Verify-AwsDbEnvLoader.ps1`
- Modify: `.gitignore`

**Interfaces:**
- `.env.aws` keys: `MYSQL_HOST`, `MYSQL_PORT`, `MYSQL_DATABASE`, `MYSQL_USER`, `MYSQL_PASSWORD`, `MYSQL_SSL_MODE`, `SQLSERVER_HOST`, `SQLSERVER_PORT`, `SQLSERVER_DATABASE`, `SQLSERVER_USER`, `SQLSERVER_PASSWORD`.
- `Import-AwsDbEnv.ps1` resolves `.env.aws` beside itself, validates required keys, and sets `MYSQL_HOST`, `MYSQL_PORT`, `SQLSERVER_HOST`, `SQLSERVER_PORT`, `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_PASSWORD`, `DB_SSL_MODE`, and `DB_CONNECTION` in the current PowerShell session.
- `.env.aws.example` contains safe empty placeholders and standard port/TLS defaults only; it contains no usable secret.

- [x] **Step 1: Write loader checks first**

Add assertions to `tests/Verify-AwsDbEnvLoader.ps1` for successful mapping of both database configs, correct encrypted SQL Server flags, preservation of a quoted password containing `;` and `#`, and a clear error for a missing required key.

- [x] **Step 2: Run the checks and confirm they fail for the missing loader**

Run: `powershell -NoProfile -File .\tests\Verify-AwsDbEnvLoader.ps1`
Expected: FAIL because `Import-AwsDbEnv.ps1` is not present.

- [x] **Step 3: Add `.env.aws.example`, parser/validator, SQL connection builder, and secret ignore rule**

The loader must not print values. Add `/.env.aws` to `.gitignore`; leave `.env.aws.example` trackable.

- [x] **Step 4: Run the loader checks**

Run: `powershell -NoProfile -File .\tests\Verify-AwsDbEnvLoader.ps1`
Expected: PASS for mapping, quoting, TLS flags, and missing-value handling.

### Task 2: Configurable MySQL TLS for both Java servers

**Files:**
- Modify: `TG.1.1 SOAP_JAVA_BDDNUBE_NRC36883_GR09/04. SERVIDOR/WS_EurekaBank_SOAPJAVA_GR09/src/main/java/ec/edu/monster/db/AccesoDB.java`
- Modify: `TG.1.1 SOAP_JAVA_BDDNUBE_NRC36883_GR09/04. SERVIDOR/WS_EurekaBank_SOAPJAVA_GR09/src/test/java/ec/edu/monster/db/MySqlConnectionSettingsTest.java`
- Modify: `TG.1.3 RESTFUL_JAVA_BDDNUBE_NRC36883_GR09/04. SERVIDOR/WS_EurekaBank_RESTJAVA_GR09/src/main/java/ec/edu/monster/db/AccesoDB.java`
- Modify: `TG.1.3 RESTFUL_JAVA_BDDNUBE_NRC36883_GR09/04. SERVIDOR/WS_EurekaBank_RESTJAVA_GR09/src/test/java/ec/edu/monster/db/MySqlConnectionSettingsTest.java`

**Interfaces:**
- `connectionSettings(Map<String,String>)` continues returning each module's existing `ConnectionSettings` record.
- Both implementations read `DB_SSL_MODE`; default remains `DISABLED`; accepted values are Connector/J's `DISABLED`, `PREFERRED`, `REQUIRED`, `VERIFY_CA`, and `VERIFY_IDENTITY`.

- [x] **Step 1: Add tests for AWS TLS mode and invalid values**

Assert that `DB_SSL_MODE=REQUIRED` produces a JDBC URL ending in `sslMode=REQUIRED`, local empty configuration still produces `sslMode=DISABLED`, and an unsupported mode is rejected.

- [ ] **Step 2: Run each focused Maven test and confirm the configured-mode assertion fails**

Run from each server directory: `mvn -o -Dtest=MySqlConnectionSettingsTest test`
Expected: FAIL only for the not-yet-supported SSL override/validation.

Status: Maven could not reach the assertion because Java 21 fails with `AccessDeniedException` while closing classpath JARs. A direct `javac` probe verified the initial failing case and final behavior instead.

- [x] **Step 3: Implement validated `DB_SSL_MODE` handling in both `AccesoDB` classes**

Normalize the value to uppercase, allow only the five listed Connector/J modes, and include it in the generated JDBC URL.

- [ ] **Step 4: Run each focused Maven test**

Run from each server directory: `mvn -o -Dtest=MySqlConnectionSettingsTest test`
Expected: PASS.

Status: Not verified through Maven in this environment; rerun locally. Direct `javac` probes passed for SOAP and REST, including exact password whitespace.

### Task 3: AWS setup and schema guide

**Files:**
- Create: `AWS-DATABASE-SETUP.md`
- Create: `TG.1.1 SOAP_JAVA_BDDNUBE_NRC36883_GR09/README.md`
- Modify: `TG.1.2 SOAP_DOTNET_BDDNUBE_NRC36883_GR09/README.md`
- Modify: `TG.1.3 RESTFUL_JAVA_BDDNUBE_NRC36883_GR09/README.md`
- Modify: `TG.1.4 RESTFUL_DOTNET_BDDNUBE_NRC36883_GR09/README.md`

**Interfaces:**
- The guide names the exact `.env.aws` fields, gives the PowerShell dot-source command `. .\Import-AwsDbEnv.ps1`, and links to existing server start commands.
- The guide identifies MySQL SOAP schema/data initialization followed by the one-time `20261031-movimiento-orden-global.sql` migration, plus SQL Server schema initialization scripts.

- [x] **Step 1: Add the shared guide**

Document RDS endpoint/port values, database/user/password fields, TLS settings, restricted security-group ingress, shared schemas, and the fact that the environment must be loaded before starting Payara/NetBeans or `dotnet run`.

- [x] **Step 2: Link each project README to the shared guide**

Add a short pointer in each README without duplicating or replacing its local-development instructions.

- [x] **Step 3: Review configuration coverage**

Confirm every `.env.aws.example` key is consumed by `Import-AwsDbEnv.ps1`, the loader's output variable names match the four server entry points, and no actual credentials appear in the guide, examples, or tracked changes.

### Task 4: Local AWS configuration smoke check

**Files:**
- No new files.

**Estado:** Pendiente hasta que se completen los valores reales en .env.aws y las instancias RDS permitan conexiones desde esta computadora.

**Interfaces:**
- Uses the real `.env.aws` only after the user enters their own AWS values; actual credentials are never requested in chat.

- [ ] **Step 1: Check network reachability**

Run `Test-NetConnection <MYSQL_HOST> -Port <MYSQL_PORT>` and `Test-NetConnection <SQLSERVER_HOST> -Port <SQLSERVER_PORT>` from the same PC that will run the apps.
Expected: both show `TcpTestSucceeded: True`.

- [ ] **Step 2: Start the Java SOAP and REST servers in sessions that inherit the loaded environment**

Expected: both start without JDBC connection errors.

- [ ] **Step 3: Start the .NET SOAP and REST servers in sessions that inherit the loaded environment**

Expected: both start without SQL Server login or TLS errors.

- [ ] **Step 4: Exercise read-only operations through each project's API/client**

Expected: login and account/movement queries succeed for available sample accounts. Do not run deposits, withdrawals, or transfers during connection verification.

## Plan Self-Review

- Spec coverage: credential separation, file loading, Java TLS, SQL Server encryption, schema compatibility, AWS network rules, and user-run connection checks are each assigned above.
- Step scan: tests, implementation files, environment names, commands, and expected outcomes are explicit.
- Type/name consistency: Java uses the existing `ConnectionSettings` records and both .NET servers consume the `DB_CONNECTION` variable.
- Review focus: loader inputs and escaping are covered by Task 1; SSL modes by Task 2; schema/network conditions by Tasks 3-4.
- Proportion: three implementation tasks plus an external smoke check; no business-logic or provider migration is included.
