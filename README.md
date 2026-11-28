# RubricAI

Teachers define exams with per-question rubrics. Students submit descriptive answers, and the system evaluates them against the rubric. See [`spec.md`](spec.md) for the full v2 specification and [`PLAN.md`](PLAN.md) for the implementation plan.

## What exists today (ST-0 scaffold, ST-1 auth, ST-2 LLM, ST-3 exam management, ST-4 submissions & publishing, ST-5 stream worker, ST-6 evaluation pipeline, ST-7 review & demo seed)

- Spring Boot 3.5 backend skeleton in [`backend/`](backend) (Java 21, Maven wrapper included), organised by feature package.
- Flyway migrations V1 (users, exams, questions, criteria, pgvector), V2 (`submissions` table with idempotency constraint and `published_at`), and V3 (`evaluations`, `criterion_scores`, `evaluation_audit`). Hibernate runs with `ddl-auto=validate`.
- One error format (`ApiError`) for every failing request, a request trace id (`X-Trace-Id` header, in logs and in error bodies), and a `PageResponse` envelope for lists.
- Startup-validated configuration for JWT, CORS, rate limits, streams, worker, reconciler, injection patterns, and scoring/LLM properties.
- `GET /actuator/health` (public).
- Authentication: `POST /api/auth/register`, `POST /api/auth/login`, and `GET /api/auth/me` (`{id, email, role}`). Passwords are hashed with BCrypt, login returns a signed JWT (HS256) with its expiry and role. Roles are `TEACHER` and `STUDENT`.
- Login is rate limited to 5 attempts per minute per client IP and email.
- LLM access behind `LlmClient` and `EmbeddingClient` interfaces with deterministic mocks (`mock` profile) and OpenAI-compatible client.
- Exam, question and rubric-criterion management:
  - Teachers: full CRUD on own exams, questions, and criteria with ownership enforcement.
  - Students: read-only access with answer keys and embeddings stripped.
  - Submission guard prevents deleting exams/questions or changing rubrics and question marks once submissions exist.
- Submissions & Job Publishing (ST-4):
  - `POST /api/submissions` (STUDENT only): requires `Idempotency-Key` header (1–100 printable chars) and validates rubric completeness (422 if incomplete). Returns 202 Accepted with `Location`.
  - Idempotent: Replaying the same key and same body returns the original 202 submission. Replaying the same key with different question/answer returns 409 Conflict.
  - Unique constraint race guard: Concurrent submissions safely yield 1 database row and 1 Redis stream message.
  - After-commit Redis publishing: Evaluation jobs published to `eval.jobs` Redis stream post-commit; on success `published_at` is set.
  - `PendingSubmissionReconciler`: Scheduled background task recovers and publishes any unpublished pending submissions if Redis was temporarily unavailable.
  - Submission rate limiting: 10 per minute per student (429 with `Retry-After`).
  - Student submission reads: `GET /api/submissions` (paginated, newest first) and `GET /api/submissions/{id}` (own submissions only; returns 404 for other students). Includes student-safe evaluation summaries when `AUTO_APPROVED` or `REVIEWED`, and hides scores when `NEEDS_REVIEW`.
- Redis Streams Worker, Retry & DLQ (ST-5):
  - `StreamInitializer` creates consumer group `eval-workers` on `eval.jobs` with `MKSTREAM` at startup.
  - `EvalStreamConsumer` (`rubricai.worker.enabled=true` by default) reads jobs via `XREADGROUP` with a bounded worker pool and graceful shutdown.
  - `EvalRetryReclaimer` reclaims stalled/orphaned pending entries via `XPENDING` + `XCLAIM` using capped exponential backoff (2s, 4s) and orphan idle time (120s).
  - Permanent errors and exhausted retries route to `eval.dlq` (`MAXLEN ~`) and mark the submission `FAILED`.
- Evaluation Pipeline & Hybrid Scoring (ST-6):
  - `InjectionDetector` (configurable NFKC/regex heuristics) and `PromptBuilder` (per-request random-nonce delimiters labelling student answers as untrusted data).
  - `LlmResponseValidator` enforces strict JSON schema, rubric criterion coverage, and 0.5-step range checks with 1 repair retry, plus soft verbatim-quote evidence verification.
  - `HybridScorer` and `ConfidenceCalculator`: `total_ai_score` is the exact sum of criterion scores; embedding cosine similarity and keyword coverage validate it via `signal_ratio`, `gap`, and `confidence`, routing low-confidence, high-gap, or injection-flagged answers to `NEEDS_REVIEW`.
- Teacher Review, Override, Audit & Demo Seed (ST-7):
  - `GET /api/reviews` (paginated `NEEDS_REVIEW` queue for caller's exams, ordered lowest confidence first, with reason flags) and `GET /api/evaluations/{id}` (full detail including model answer, signals, criteria, and audit history).
  - `PUT /api/evaluations/{id}/override`: optimistic-locked (`@Version` -> 409) criterion override (`OVERRIDE`) or confirm-as-is (`CONFIRM`), recomputing `total_final_score` server-side while keeping `ai_score` immutable and writing `evaluation_audit` rows.
  - Full endpoint contract documented in [`API.md`](API.md).
  - Optional `DemoDataLoader` (`mock` profile + `DEMO_SEED=true` / `rubricai.demo.seed=true`) seeding an Operating Systems exam and 8 evaluated submissions.
- `docker-compose.yml` with PostgreSQL 16 + pgvector and Redis 7.
- Unit and Testcontainers integration tests covering auth, exams, submissions, idempotency, concurrency, rate limits, publisher gap & reconciliation, submission guards, stream worker/retry/DLQ, injection defense, validation, and hybrid scoring.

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

### Try the submission API (idempotency & stream publishing)

With the backend running under the `mock` profile (new PowerShell window):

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

# Teacher creates exam, question (10 marks), and rubric criterion (10 marks)
$exam = Invoke-RestMethod -Method Post -Uri "$base/api/exams" -Headers $teacher -ContentType application/json `
    -Body (@{ title = "Chemistry Quiz" } | ConvertTo-Json)
$question = Invoke-RestMethod -Method Post -Uri "$base/api/exams/$($exam.id)/questions" -Headers $teacher -ContentType application/json `
    -Body (@{ text = "Explain covalent bonding."; modelAnswer = "Sharing electrons."; keywords = @("covalent"); maxMarks = 10 } | ConvertTo-Json)
Invoke-RestMethod -Method Post -Uri "$base/api/questions/$($question.id)/criteria" -Headers $teacher -ContentType application/json `
    -Body (@{ description = "Sharing electrons"; maxMarks = 10 } | ConvertTo-Json) | Out-Null

# Student submits answer (Idempotency-Key header is required)
$headers = $student + @{ "Idempotency-Key" = "sub-key-$run" }
$subBody = @{ questionId = $question.id; answerText = "Atoms share electrons to achieve stability." } | ConvertTo-Json

# First submission: 202 Accepted
$res1 = Invoke-RestMethod -Method Post -Uri "$base/api/submissions" -Headers $headers -ContentType application/json -Body $subBody
"Submission 1 ID: $($res1.id), status: $($res1.status)"

# Replay with same key: returns the SAME submission ID (202 Accepted)
$res2 = Invoke-RestMethod -Method Post -Uri "$base/api/submissions" -Headers $headers -ContentType application/json -Body $subBody
"Submission 2 ID: $($res2.id), status: $($res2.status)"

# Check the Redis stream length (should be 1, because replay did not publish a duplicate)
# docker compose exec redis redis-cli XLEN eval.jobs

# Poll GET /api/submissions/{id} until the worker completes evaluation
do {
    Start-Sleep -Milliseconds 300
    $polled = Invoke-RestMethod -Uri "$base/api/submissions/$($res1.id)" -Headers $student
    "Polled status: $($polled.status)"
} while ($polled.status -in @("PENDING", "PROCESSING"))
$polled | ConvertTo-Json -Depth 5

# Verify PEL is empty (0 pending) and DLQ is empty (0)
# docker compose exec -T redis redis-cli XPENDING eval.jobs eval-workers
# docker compose exec -T redis redis-cli XLEN eval.dlq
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

## Demo Data Seed (`mock` profile)

Start the backend with `--spring.profiles.active=mock` and `--rubricai.demo.seed=true` (or `DEMO_SEED=true`) to idempotently seed `"Operating Systems: Mid-Term"` (3 questions, 10 criteria, 8 evaluated submissions):

- **Teacher:** `teacher@rubricai.demo` / `DemoPassword123!`
- **Student 1:** `student1@rubricai.demo` / `DemoPassword123!`
- **Student 2:** `student2@rubricai.demo` / `DemoPassword123!`

## Future Scope

Everything in [`PLAN.md`](PLAN.md) beyond ST-7 is not built yet: exam analytics, observability (Prometheus/Grafana), the React frontend, and the backend service in Docker Compose.
