# RubricAI

Teachers define exams with per-question rubrics. Students submit descriptive answers, and the system evaluates them against the rubric. See [`spec.md`](spec.md) for the full v2 specification and [`PLAN.md`](PLAN.md) for the implementation plan.

## What exists today (ST-0: scaffold and infrastructure)

- Spring Boot 3.5 backend skeleton in [`backend/`](backend) (Java 21, Maven wrapper included), organised by feature package. Feature packages are empty placeholders until their sub-task.
- Flyway migration V1: `vector` extension and the `users`, `exams`, `questions`, `rubric_criteria` tables. Hibernate runs with `ddl-auto=validate`.
- One error format (`ApiError`) for every failing request, a request trace id (`X-Trace-Id` header, in logs and in error bodies), and a `PageResponse` envelope for lists.
- Startup-validated configuration for JWT, `CONFIDENCE_THRESHOLD`, `GAP_THRESHOLD` and `SIGNAL_WEIGHTS`. The app refuses to start on bad values.
- `GET /actuator/health`.
- `docker-compose.yml` with PostgreSQL 16 + pgvector and Redis 7, both with healthchecks.
- Tests: a Testcontainers smoke test (PostgreSQL + pgvector, Redis) and configuration validation tests.

There are no business endpoints yet (no auth, exams, submissions or evaluation).

## Prerequisites

Java 21 and Docker. Maven is not needed because the wrapper is included.

## Run locally

From the repository root:

```powershell
# 1. Create your local config. .env is git-ignored. Edit DB_PASSWORD and JWT_SECRET (32+ characters).
Copy-Item .env.example .env

# 2. Start PostgreSQL and Redis and wait until both are healthy.
docker compose up -d --wait

# 3. Start the backend with the mock profile (no LLM key needed).
cd backend
./mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=mock"
```

On macOS or Linux use `./mvnw` instead of `./mvnw.cmd`.

Then check `http://localhost:8080/actuator/health`. It should report `{"status":"UP"}`.

If port 5432 is already in use on your machine, set `POSTGRES_PORT` (for example `5433`) and the same port in `DB_URL` in `.env`.

Stop the databases with `docker compose down`. Add `-v` to also delete the database volume.

## Run the tests

Docker must be running because the integration tests start PostgreSQL and Redis containers (the first run downloads the images).

```powershell
cd backend
./mvnw.cmd verify
```

## Configuration

All settings come from environment variables. See [`.env.example`](.env.example) for the full list with placeholders. No secrets are stored in the repository.

## Future Scope

Everything in [`PLAN.md`](PLAN.md) beyond ST-0 is not built yet: authentication, exam and rubric management, submissions, the Redis Streams evaluation worker, hybrid scoring, the review queue, analytics, observability, the React frontend, and the backend service in Docker Compose.
