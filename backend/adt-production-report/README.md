# Local database setup

The backend connects to PostgreSQL at `localhost:5432/adt_production` as `postgres` by default. Set `DB_PASSWORD` in the process environment, or copy `config/database.properties.example` to `config/database.properties` and replace the sample password with the actual password for that PostgreSQL user. The local file is ignored by Git.

Start the backend from this directory so Spring Boot finds `./config/database.properties`:

```powershell
.\mvnw.cmd spring-boot:run
```

If you run from an IDE, set its working directory to `backend/adt-production-report` or use the `DB_URL`, `DB_USERNAME`, and `DB_PASSWORD` environment variables in its run configuration. Environment variables take precedence over the local file, so remove any stale `DB_PASSWORD` value from the run configuration.

## Flyway migration locations

The default local configuration loads `db/migration` and `db/migration_deferred`, keeping V90–V94 visible on local databases where they were already applied. The Azure image activates the `prod` profile, which loads only `db/migration` (V00–V89) and sets Flyway target V89. Production tolerates applied V90–V94 history entries while a startup check rejects any other missing or future migration. Startup runs `migrate` without automatic `repair` and does not remove or rewrite deferred history entries.

On a V89 database, Work Details assignment/completion timestamps are unavailable until V93 creates `production_work_timestamps`. The application omits those timestamps and skips their storage while the table is absent; other Work Details data remains available. Until V94 creates `production_work_details.manage` and grants it to the Admin role, Work Details management actions are denied, including save/publish/discard, source-file and split configuration changes, File Status changes, and the Production report download. Viewing still requires the existing Production view grant. No grant is synthesized by the application.

To enable the deferred features later, an authorized database operator should first review the target's `flyway_schema_history` for V90–V94, take a verified backup, and run a one-time Flyway migration with both directories and `outOfOrder=true` using a migration account with the required DDL and data-change privileges. For example, from the repository root with a suitable Flyway CLI and PostgreSQL driver configured, set `FLYWAY_URL`, `FLYWAY_USER`, and `FLYWAY_PASSWORD` in the operator's secure environment, then run:

```text
flyway -locations=filesystem:backend/adt-production-report/src/main/resources/db/migration,filesystem:backend/adt-production-report/src/main/resources/db/migration_deferred -outOfOrder=true info
flyway -locations=filesystem:backend/adt-production-report/src/main/resources/db/migration,filesystem:backend/adt-production-report/src/main/resources/db/migration_deferred -outOfOrder=true migrate
```

Review `info` before `migrate` and proceed only when the intended pending migrations are among V90–V94. Verify the resulting history and authorized V94 grants, then restart the application to refresh V93 table availability. The normal production profile remains limited to V89. Do not enable automatic `repair` or grant migration privileges to the normal application account for this procedure.
