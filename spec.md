# RubricAI SPEC (v2)

## Goal
Teachers define exams with per-question rubrics. Students submit descriptive answers.
The system evaluates each answer against the rubric asynchronously, explains every score
with an evidence quote, flags low-confidence results for teacher review, and keeps a full
audit trail of overrides.

## Non-goals (do NOT build)
OCR/handwriting, multi-tenancy, payments, email/SMS, microservices, Kubernetes, Kafka,
social login, file uploads, real-time websockets.

## Stack
Java 21, Spring Boot 3.x (Maven), PostgreSQL 16 + pgvector, Redis 7 (Streams),
Flyway, React 18 + TypeScript + Vite + Tailwind + TanStack Query,
Micrometer + Prometheus + Grafana, Docker Compose, JUnit 5 + Testcontainers + Mockito.

## Roles
TEACHER: owns exams, rubrics, review queue, overrides, analytics.
STUDENT: submits answers, views own results only.

## Domain
- User(id, email unique, password_hash, role)
- Exam(id, teacher_id, title)
- Question(id, exam_id, text, model_answer, keywords text[], max_marks, model_embedding vector)
- RubricCriterion(id, question_id, description, max_marks). Sum of criteria marks == question.max_marks.
- Submission(id, question_id, student_id, answer_text, idempotency_key unique per student, status, injection_flag)
- Evaluation(id, submission_id unique, total_ai_score, total_final_score, confidence, status, reviewed_by, reviewed_at, version @Version)
- CriterionScore(id, evaluation_id, criterion_id, ai_score, final_score, justification, evidence)

## State machines
Submission: PENDING → PROCESSING → DONE | FAILED
Evaluation: AUTO_APPROVED | NEEDS_REVIEW → REVIEWED (after teacher override/confirm)

## API (all under /api, JSON, DTOs only)
POST /auth/register, POST /auth/login
Teacher: CRUD /exams, /exams/{id}/questions, /questions/{id}/criteria;
         GET /reviews (NEEDS_REVIEW, paginated); PUT /evaluations/{id}/override; GET /analytics/exams/{id}
Student: GET /exams; POST /submissions (Idempotency-Key header, returns 202);
         GET /submissions/{id}; GET /submissions (own, paginated)
Ops: /actuator/health, /actuator/prometheus

## Evaluation pipeline
1. POST /submissions stores row (PENDING), publishes job to Redis Stream `eval.jobs`, returns 202.
2. Worker (consumer group `eval-workers`) sets PROCESSING, runs injection heuristic,
   calls LlmClient with rubric + delimited untrusted answer, validates JSON schema.
   One repair retry on invalid output. On error: exponential backoff, max 3 attempts,
   then move to `eval.dlq` and mark FAILED.
3. Scoring: each criterion ai_score comes from the LLM (0..criterion max, step 0.5).
   total_ai_score = sum of criterion ai_scores, so the breakdown always adds up.
   Hybrid signals VALIDATE the LLM score; they never change the total:
   llm_ratio = total_ai_score / max_marks
   semantic_sim = cosine(embedding(answer), question.model_embedding), clamped 0..1
   keyword_cov = matched keywords / total keywords (omit if no keywords defined)
   signal_ratio = 0.67*semantic_sim + 0.33*keyword_cov  (weights in config; semantic_sim only if no keywords)
   gap = abs(llm_ratio - signal_ratio)
   confidence = clamp(0.6*llm_self_confidence + 0.4*(1 - gap), 0, 1)
4. NEEDS_REVIEW if confidence < CONFIDENCE_THRESHOLD (default 0.65) OR gap > GAP_THRESHOLD
   (default 0.35) OR injection_flag. Otherwise AUTO_APPROVED.
5. total_final_score = total_ai_score until a teacher overrides; after override it is the
   sum of final criterion scores. ai_score is NEVER overwritten.

## Security rules
- Student answer is untrusted data: delimited, labelled as data, instructions inside it ignored.
- LLM output must pass JSON-schema validation and score-range checks before saving.
- JWT (env secret, TTL), BCrypt, method security, ownership checks on every resource.
- No secrets in code or git. `.env.example` only. Rate limit login and submissions (Redis).

## Config (env vars)
DB_URL, DB_USER, DB_PASSWORD, REDIS_HOST, JWT_SECRET, JWT_TTL_MINUTES,
LLM_PROVIDER, LLM_BASE_URL, LLM_API_KEY, LLM_MODEL, EMBEDDING_MODEL, EMBEDDING_DIMENSION,
CONFIDENCE_THRESHOLD, SIGNAL_WEIGHTS, GAP_THRESHOLD.
Spring profile `mock` uses deterministic Mock clients (demo without API key).

## Code rules
Package by feature (auth, exam, submission, evaluation, llm, common). Controller → service → repository.
Never expose entities. Flyway only (no ddl-auto). Interfaces for LlmClient/EmbeddingClient.
Global exception handler with one error format. Validation annotations. Pagination on lists.
Handle optimistic-lock conflicts with 409. Comment non-obvious logic (locking, idempotency, retries, injection).

## Testing
Unit tests for services and scoring math. Testcontainers for repositories and the Redis stream flow.
Tests for: idempotency, retry/DLQ, 401/403, injection handling, override keeps ai_score.

## Documentation rule
After each feature, update ARCHITECTURE.md (flow, design decisions, why). README describes
only what exists; unbuilt items go under "Future Scope".

## Definition of done
Fresh clone + `docker compose up --build` runs the full flow in the browser as both roles,
with the mock profile and with a real key. No secrets in git history. All tests pass.