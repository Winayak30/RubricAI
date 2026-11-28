# RubricAI — Automated Descriptive Answer Evaluation System

**RubricAI** (*"The Marked Paper"*) is a full-stack descriptive answer grading platform where AI proposes criterion-by-criterion marks, independent semantic and keyword signals verify the score, and teachers hold the final mark with an immutable audit trail.

For step-by-step installation, prerequisites, and environment setup after cloning, see **[`SETUP.md`](SETUP.md)**. For the complete REST contract, see **[`API.md`](API.md)**.

---

## Quick Start

```powershell
# 1. Copy environment template and set DB_PASSWORD + JWT_SECRET (32+ chars)
Copy-Item .env.example .env

# 2. Start PostgreSQL 16 (pgvector) and Redis 7
docker compose up -d --wait

# 3. Start backend in demo mock mode (no LLM API key needed)
cd backend
./mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=mock" "-Dspring-boot.run.arguments=--rubricai.demo.seed=true"

# 4. In a new terminal, start the React frontend
cd frontend
npm ci
npm run dev
```

Open **`http://localhost:5173`** and click any **Use demo account** row to explore the teacher and student workflows.

---

## Tech Stack

- **Backend:** Java 21, Spring Boot 3.5, Spring Security (JWT HS256 + BCrypt), Spring Data JPA, Flyway (`V1`–`V3`), Redis 7 Streams, PostgreSQL 16 + `pgvector`
- **Testing:** JUnit 5, Mockito, Testcontainers (PostgreSQL + Redis)
- **Frontend:** React 18, TypeScript, Vite, Tailwind CSS, TanStack Query, React Router

---

## What Is Built

### Backend (`backend/`)
- **Auth & Rate Limiting:** `POST /api/auth/register`, `POST /api/auth/login`, `GET /api/auth/me`, role-based authorization (`TEACHER` / `STUDENT`), BCrypt passwords, HS256 JWTs, per-IP/email login rate limiting (5/min), and unified `ApiError` responses with `X-Trace-Id`.
- **Exam & Rubric Management:** Teacher CRUD for exams, questions (with teacher-only `modelAnswer` and `keywords`), and 0.5-step rubric criteria. Submission guards lock question text, max marks, and criteria edits once student submissions exist, and student endpoints strip answer keys and embeddings.
- **Asynchronous Submissions & Idempotency:** `POST /api/submissions` requires `Idempotency-Key` and complete rubrics (422 otherwise), prevents duplicate submissions under concurrent requests (409 on mismatched payload replay), rate-limits at 10/min, publishes jobs to Redis Stream `eval.jobs` after DB commit, and recovers missed publishes via `PendingSubmissionReconciler`.
- **Stream Worker, Retry & DLQ:** `StreamInitializer` creates consumer group `eval-workers`, `EvalStreamConsumer` processes jobs concurrently, `EvalRetryReclaimer` reclaims stalled entries with capped exponential backoff (`2s`, `4s`), and exhausted/permanent failures move to `eval.dlq` and mark submissions `FAILED`.
- **Hybrid Evaluation Pipeline & Injection Defense:**
  - `InjectionDetector` (NFKC normalization + configurable regex patterns) and `PromptBuilder` (per-request nonce delimiters isolating student answers as untrusted data).
  - Strict JSON validation (`LlmResponseValidator`) with 1 repair retry plus verbatim evidence-quote verification.
  - `HybridScorer` + `ConfidenceCalculator` combine `0.67` semantic cosine similarity and `0.33` keyword coverage into `expectedRatio`, compute `gap` and calibrated `confidence`, and route flagged, low-confidence, or large-gap answers to `NEEDS_REVIEW`.
- **Teacher Review, Override & Audit:** `GET /api/reviews` (lowest confidence first with reason chips), `GET /api/evaluations/{id}` (answer, evidence, signals, criteria, audit history), and `PUT /api/evaluations/{id}/override` with `@Version` optimistic locking (`409` on conflict), immutable `aiScore`, server-side `totalFinalScore` recompute, and append-only `evaluation_audit` (`OVERRIDE` / `CONFIRM`).

### Frontend (`frontend/`)
- **Teacher Desk:** Exam Ledger (`TeacherExamsPage`), Question & Rubric Builder (`ExamBuilderPage`), Review Queue (`ReviewQueuePage` with `examId` filter and reason chips), and Hero Review Detail (`ReviewDetailPage` with 3-level hierarchy, ochre evidence highlighting, prompt-injection alert, read-only AI vs 0.5-step editable Final marks, horizontal `SignalScale`, and vertical audit timeline).
- **Student Desk:** Exam & Question browser (`StudentExamsPage`), ruled Answer Paper with live word count and backoff status polling (`StudentSubmitPage`), Submissions Ledger (`StudentSubmissionsPage`), and Marked Paper (`StudentSubmissionResultPage`, hiding scores/criteria while `NEEDS_REVIEW`).
- **Transparency & Method:** Public [`/how-scoring-works`](frontend/src/pages/HowScoringWorksPage.tsx) walkthrough with pipeline diagram.

---

## Repository Structure

```text
RubricAI/
├── backend/            # Spring Boot 3.5 API, Flyway migrations, worker, evaluation pipeline & tests
├── frontend/           # React + TypeScript + Vite + Tailwind + TanStack Query UI
├── API.md              # Endpoint and DTO contract
├── ARCHITECTURE.md     # System design and worker architecture notes
├── SETUP.md            # Detailed clone-to-run prerequisites, env vars, and troubleshooting
├── docker-compose.yml  # PostgreSQL 16 (pgvector) + Redis 7
└── .env.example        # Environment variable template
```

---

## Tests

Run all backend unit and Testcontainers integration tests (Docker required):
```powershell
cd backend
./mvnw.cmd verify
```

Build and typecheck the frontend:
```powershell
cd frontend
npm run build
```

---

## Future Scope

- Exam-level analytics endpoint and dashboard (`GET /api/analytics/exams/{id}`)
- Prometheus + Grafana observability stack for pipeline throughput, latency, and DLQ monitoring
- Full production Docker Compose setup bundling the backend and Nginx-served frontend
