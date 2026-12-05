# Local database setup

The backend connects to PostgreSQL at `localhost:5432/adt_production` as `postgres` by default. Set `DB_PASSWORD` in the process environment, or copy `config/database.properties.example` to `config/database.properties` and replace the sample password with the actual password for that PostgreSQL user. The local file is ignored by Git.

Start the backend from this directory so Spring Boot finds `./config/database.properties`:

```powershell
.\mvnw.cmd spring-boot:run
```

If you run from an IDE, set its working directory to `backend/adt-production-report` or use the `DB_URL`, `DB_USERNAME`, and `DB_PASSWORD` environment variables in its run configuration. Environment variables take precedence over the local file, so remove any stale `DB_PASSWORD` value from the run configuration.
