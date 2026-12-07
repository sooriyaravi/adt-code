# Local database setup

The backend connects to PostgreSQL at `localhost:5432/adt_production` as `postgres` by default. Set `DB_PASSWORD` in the process environment, or copy `config/database.properties.example` to `config/database.properties` and replace the sample password with the actual password for that PostgreSQL user. The local file is ignored by Git.

Start the backend from this directory so Spring Boot finds `./config/database.properties`:

```powershell
.\mvnw.cmd spring-boot:run
```

If you run from an IDE, set its working directory to `backend/adt-production-report` or use the `DB_URL`, `DB_USERNAME`, and `DB_PASSWORD` environment variables in its run configuration. Environment variables take precedence over the local file, so remove any stale `DB_PASSWORD` value from the run configuration.

## Flyway migration locations

The default local configuration loads `db/migration` and `db/migration_deferred`. This keeps V90–V92 visible to Flyway on local databases where they were already applied. The Azure image activates the `prod` profile, which loads only `db/migration`; V93 and V94 remain in that primary directory. Production tolerates missing V90–V92 history entries while a startup check rejects any other missing migration. Startup runs `migrate` without an automatic `repair`, so it cannot mark absent deferred scripts as deleted. Review the target's Flyway history before a production release.

To apply V90–V92 later, an authorized database operator should first review the target's `flyway_schema_history`, confirm V93/V94 status, take a verified backup, and run a one-time Flyway migration with both directories and `outOfOrder=true` using a migration account with the required DDL and data-change privileges. For example, from the repository root with a suitable Flyway CLI and PostgreSQL driver configured, set `FLYWAY_URL`, `FLYWAY_USER`, and `FLYWAY_PASSWORD` in the operator's secure environment, then run:

```text
flyway -locations=filesystem:backend/adt-production-report/src/main/resources/db/migration,filesystem:backend/adt-production-report/src/main/resources/db/migration_deferred -outOfOrder=true info
flyway -locations=filesystem:backend/adt-production-report/src/main/resources/db/migration,filesystem:backend/adt-production-report/src/main/resources/db/migration_deferred -outOfOrder=true migrate
```

Review `info` before `migrate` and proceed only when the intended pending migrations are V90–V92. Verify the resulting history, then continue normal production startup with only the primary location. Do not enable automatic `repair` or grant migration privileges to the normal application account for this procedure.
