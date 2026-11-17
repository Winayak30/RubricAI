# RubricAI

Teachers define exams with per-question rubrics. Students submit descriptive answers, and the system evaluates them against the rubric. See [`spec.md`](spec.md) for the full v2 specification and [`PLAN.md`](PLAN.md) for the implementation plan.

## What exists today (ST-0 scaffold, ST-1 authentication, ST-2 LLM clients)

- Spring Boot 3.5 backend skeleton in [`backend/`](backend) (Java 21, Maven wrapper included), organised by feature package. Feature packages are empty placeholders until their sub-task.
- Flyway migration V1: `vector` extension and the `users`, `exams`, `questions`, `rubric_criteria` tables. Hibernate runs with `ddl-auto=validate`.
- One error format (`ApiError`) for every failing request, a request trace id (`X-Trace-Id` header, in logs and in error bodies), and a `PageResponse` envelope for lists.
- Startup-validated configuration for JWT, `CONFIDENCE_THRESHOLD`, `GAP_THRESHOLD` and `SIGNAL_WEIGHTS`. The app refuses to start on bad values.
- `GET /actuator/health` (public).
- Authentication: `POST /api/auth/register` and `POST /api/auth/login`. Passwords are hashed with BCrypt, login returns a signed JWT (HS256) with its expiry and role, and every other endpoint requires `Authorization: Bearer <token>`. Roles are `TEACHER` and `STUDENT`, enforced with method security.
- Login is rate limited to 5 attempts per minute per client IP and email (Redis). The 6th attempt returns 429 with a `Retry-After` header. Limits are set under `rubricai.rate-limit.login` in `application.yml`.
- 401, 403 and 429 use the same `ApiError` body as every other error. CORS allows only `FRONTEND_ORIGIN`.
- The app refuses to start if `JWT_SECRET` is missing or shorter than 32 characters.
- LLM access behind two interfaces, `LlmClient` and `EmbeddingClient`. With the `mock` profile, deterministic keyless mocks are used (word-hash embeddings, rubric-overlap scoring with verbatim evidence, and trigger markers such as `[[mock:fail-transient]]` for failure demos). Without it, one OpenAI-compatible HTTP client is used (`LLM_BASE_URL`, `LLM_API_KEY`, `LLM_MODEL`, `EMBEDDING_MODEL`, `EMBEDDING_DIMENSION`), with timeouts and a transient/permanent error mapping. The app refuses to start without an API key unless the `mock` profile is active. No endpoint calls these clients yet.
- `docker-compose.yml` with PostgreSQL 16 + pgvector and Redis 7, both with healthchecks.
- Tests: Testcontainers integration tests (PostgreSQL + pgvector, Redis) for the schema, register and login, the 401/403 matrix, token tampering and expiry, and rate limiting, plus unit tests for JWT handling, configuration validation, the mock clients, and the real LLM client (against a mocked HTTP server, so no network or key is needed).

There are no exam, submission or evaluation endpoints yet.

## Prerequisites

Java 21 and Docker. Maven is not needed because the wrapper is included.

## Run locally

From the repository root:

```powershell
# 1. Create your local config. .env is git-ignored. Edit DB_PASSWORD and JWT_SECRET (32+ characters).
#    The LLM_* values are only needed without the mock profile.
Copy-Item .env.example .env

# 2. Start PostgreSQL and Redis and wait until both are healthy.
docker compose up -d --wait

# 3. Start the backend with the mock profile (no LLM key needed).
cd backend
./mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=mock"
```

On macOS or Linux use `./mvnw` instead of `./mvnw.cmd`.

Then check `http://localhost:8080/actuator/health`. It should report `{"status":"UP"}`.

### Try the auth API

With the backend running (new PowerShell window):

```powershell
$base = "http://localhost:8080"
$creds = @{ email = "teacher1@example.com"; password = "password123" }
$registerBody = $creds + @{ role = "TEACHER" } | ConvertTo-Json
$loginBody = $creds | ConvertTo-Json

# Register (201). Running it again returns 409.
Invoke-RestMethod -Method Post -Uri "$base/api/auth/register" -ContentType application/json -Body $registerBody

# Login (200): returns accessToken, tokenType, expiresAt, role.
$login = Invoke-RestMethod -Method Post -Uri "$base/api/auth/login" -ContentType application/json -Body $loginBody
$login

# Protected call WITHOUT a token: 401 in the ApiError format.
curl.exe -i "$base/api/exams"

# Protected call WITH the token. No exam endpoints exist yet, so a valid token gives 404
# (also in ApiError format). That proves the token was accepted; without it you get 401.
curl.exe -i "$base/api/exams" -H "Authorization: Bearer $($login.accessToken)"
```

To see the rate limit, send six login requests with a wrong password for the same email. The sixth returns 429 with `Retry-After`.

If port 5432 is already in use on your machine, set `POSTGRES_PORT` (for example `5433`) and the same port in `DB_URL` in `.env`.

Stop the databases with `docker compose down`. Add `-v` to also delete the database volume.

## Run the tests

Docker must be running because the integration tests start PostgreSQL and Redis containers (the first run downloads the images). The tests use their own containers, so they do not touch the databases started by `docker compose`.

```powershell
cd backend
./mvnw.cmd verify
```

## Configuration

All settings come from environment variables. See [`.env.example`](.env.example) for the full list with placeholders. No secrets are stored in the repository.

## Future Scope

Everything in [`PLAN.md`](PLAN.md) beyond ST-2 is not built yet: exam and rubric management, submissions, the Redis Streams evaluation worker, hybrid scoring (the clients above are not called by anything yet), the review queue, analytics, observability, the React frontend, and the backend service in Docker Compose.
