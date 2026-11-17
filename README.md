# RubricAI

Teachers define exams with per-question rubrics. Students submit descriptive answers, and the system evaluates them against the rubric. See [`spec.md`](spec.md) for the full v2 specification and [`PLAN.md`](PLAN.md) for the implementation plan.

## What exists today (ST-0 scaffold, ST-1 authentication, ST-2 LLM clients, ST-3 exam management)

- Spring Boot 3.5 backend skeleton in [`backend/`](backend) (Java 21, Maven wrapper included), organised by feature package. Feature packages are empty placeholders until their sub-task.
- Flyway migration V1: `vector` extension and the `users`, `exams`, `questions`, `rubric_criteria` tables. Hibernate runs with `ddl-auto=validate`.
- One error format (`ApiError`) for every failing request, a request trace id (`X-Trace-Id` header, in logs and in error bodies), and a `PageResponse` envelope for lists.
- Startup-validated configuration for JWT, `CONFIDENCE_THRESHOLD`, `GAP_THRESHOLD` and `SIGNAL_WEIGHTS`. The app refuses to start on bad values.
- `GET /actuator/health` (public).
- Authentication: `POST /api/auth/register` and `POST /api/auth/login`. Passwords are hashed with BCrypt, login returns a signed JWT (HS256) with its expiry and role, and every other endpoint requires `Authorization: Bearer <token>`. Roles are `TEACHER` and `STUDENT`, enforced with method security.
- Login is rate limited to 5 attempts per minute per client IP and email (Redis). The 6th attempt returns 429 with a `Retry-After` header. Limits are set under `rubricai.rate-limit.login` in `application.yml`.
- 401, 403 and 429 use the same `ApiError` body as every other error. CORS allows only `FRONTEND_ORIGIN`.
- The app refuses to start if `JWT_SECRET` is missing or shorter than 32 characters.
- LLM access behind two interfaces, `LlmClient` and `EmbeddingClient`. With the `mock` profile, deterministic keyless mocks are used (word-hash embeddings, rubric-overlap scoring with verbatim evidence, and trigger markers such as `[[mock:fail-transient]]` for failure demos). Without it, one OpenAI-compatible HTTP client is used (`LLM_BASE_URL`, `LLM_API_KEY`, `LLM_MODEL`, `EMBEDDING_MODEL`, `EMBEDDING_DIMENSION`), with timeouts and a transient/permanent error mapping. The app refuses to start without an API key unless the `mock` profile is active. Only question saving uses the embedding client so far.
- Exam, question and rubric-criterion management (all under `/api`, JWT required):
  - Teachers: `GET/POST /exams`, `PUT/DELETE /exams/{id}`, `POST /exams/{id}/questions`, `PUT/DELETE /questions/{id}`, and `GET/POST /questions/{id}/criteria`, `PUT/DELETE /questions/{id}/criteria/{criterionId}`. A teacher sees and changes only their own exams. Someone else's exam, question or criterion returns 404, and the wrong role returns 403.
  - Students: `GET /exams`, `GET /exams/{id}`, `GET /exams/{id}/questions` and `GET /questions/{id}`. They see every exam, but a question shows only `id`, `text` and `maxMarks`: never the model answer, keywords or embedding.
  - Marks are greater than 0 and multiples of 0.5. A criterion cannot be worth more than its question. Keywords are trimmed, de-duplicated ignoring case, at most 30 of 100 characters each.
  - A teacher's question shows `rubricComplete` and `rubricMarksTotal` (do the criteria add up to the question's marks?). It is not enforced while you add criteria. Submissions will require it in a later step.
  - Saving a question computes an embedding of the model answer, and recomputes it only when the model answer changes. If the embedding call fails, the question is still saved and the embedding is computed later.
  - Questions get the next position automatically and lists are sorted by it. Lists are paged (`page`, `size`, size capped at 100). Deleting an exam deletes its questions and criteria.
  - Once submissions exist (they cannot yet, until submissions are built), deleting an exam or question, changing a rubric, and changing a question's text or marks will return 409.
- `docker-compose.yml` with PostgreSQL 16 + pgvector and Redis 7, both with healthchecks.
- Tests: Testcontainers integration tests (PostgreSQL + pgvector, Redis) for the schema, register and login, the 401/403 matrix, token tampering and expiry, rate limiting, exam ownership (404), the role matrix, validation, answer-key leak checks on student responses, the submission lock, embedding refresh and failure, rubric completeness, cascade delete, pagination and the pgvector round trip, plus unit tests for JWT handling, configuration validation, the mock clients, and the real LLM client (against a mocked HTTP server, so no network or key is needed).

There are no submission or evaluation endpoints yet.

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

# Protected call WITH the token: 200 and an empty page for a new teacher.
curl.exe -i "$base/api/exams" -H "Authorization: Bearer $($login.accessToken)"
```

To see the rate limit, send six login requests with a wrong password for the same email. The sixth returns 429 with `Retry-After`.

### Try the exam API (teacher builds an exam, student views it)

With the backend running under the `mock` profile (new PowerShell window). It registers a teacher and a student, creates an exam, a question and two criteria, then shows that the student's view has no answer key:

```powershell
$base = "http://localhost:8080"
$run = [guid]::NewGuid().ToString("N").Substring(0, 8)

function Register-AndLogin($email, $role) {
    $body = @{ email = $email; password = "password123"; role = $role } | ConvertTo-Json
    Invoke-RestMethod -Method Post -Uri "$base/api/auth/register" -ContentType application/json -Body $body | Out-Null
    $login = @{ email = $email; password = "password123" } | ConvertTo-Json
    $token = (Invoke-RestMethod -Method Post -Uri "$base/api/auth/login" -ContentType application/json -Body $login).accessToken
    return @{ Authorization = "Bearer $token" }
}
$teacher = Register-AndLogin "teacher-$run@example.com" "TEACHER"
$student = Register-AndLogin "student-$run@example.com" "STUDENT"

# Teacher: exam, question (10 marks), two criteria (6 + 4).
$exam = Invoke-RestMethod -Method Post -Uri "$base/api/exams" -Headers $teacher -ContentType application/json `
    -Body (@{ title = "Biology quiz" } | ConvertTo-Json)
$question = Invoke-RestMethod -Method Post -Uri "$base/api/exams/$($exam.id)/questions" -Headers $teacher -ContentType application/json `
    -Body (@{ text = "What is photosynthesis?"; modelAnswer = "Plants turn light, water and carbon dioxide into glucose and oxygen."; keywords = @("chlorophyll", "glucose"); maxMarks = 10 } | ConvertTo-Json)
Invoke-RestMethod -Method Post -Uri "$base/api/questions/$($question.id)/criteria" -Headers $teacher -ContentType application/json `
    -Body (@{ description = "Names the inputs"; maxMarks = 6 } | ConvertTo-Json) | Out-Null
Invoke-RestMethod -Method Post -Uri "$base/api/questions/$($question.id)/criteria" -Headers $teacher -ContentType application/json `
    -Body (@{ description = "Names the outputs"; maxMarks = 4 } | ConvertTo-Json) | Out-Null

# Teacher view: has modelAnswer and keywords, and rubricComplete = True (6 + 4 = 10).
Invoke-RestMethod -Uri "$base/api/questions/$($question.id)" -Headers $teacher | ConvertTo-Json

# Student view: ONLY id, text and maxMarks. No modelAnswer, no keywords, no embedding.
Invoke-RestMethod -Uri "$base/api/exams/$($exam.id)/questions" -Headers $student | ConvertTo-Json -Depth 5
Invoke-RestMethod -Uri "$base/api/questions/$($question.id)" -Headers $student | ConvertTo-Json

# Student on a teacher endpoint: 403.
try {
    Invoke-RestMethod -Method Post -Uri "$base/api/exams" -Headers $student -ContentType application/json `
        -Body (@{ title = "x" } | ConvertTo-Json)
} catch {
    "student POST /api/exams -> HTTP $([int]$_.Exception.Response.StatusCode)"
}
```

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

Everything in [`PLAN.md`](PLAN.md) beyond ST-3 is not built yet: submissions, the Redis Streams evaluation worker, hybrid scoring (nothing evaluates answers yet), the review queue, analytics, observability, the React frontend, and the backend service in Docker Compose.
