# RubricAI Architecture

This document records the flow, the design decisions and the reasons for them. It is updated after every feature. See [`PLAN.md`](PLAN.md) for the full plan and [`spec.md`](spec.md) for the specification.

Status: ST-0 (scaffold and infrastructure), ST-1 (authentication and security), ST-2 (LLM abstraction and mocks), ST-3 (exam, question and rubric management, completed), ST-4 (submission API and job publishing, completed), ST-5 (stream worker, retry and DLQ, completed), ST-6 (evaluation pipeline and hybrid scoring, completed), and ST-7 (review queue, override, audit, and demo seed, awaiting approval). Sections marked *planned* describe agreed design that is not built yet.

## 1. System overview

A modular monolith. One Spring Boot application will serve the REST API and run the evaluation worker. PostgreSQL 16 (with pgvector) is the system of record. Redis 7 carries the job stream and rate limiting.

**Built now:** the application skeleton, the Flyway-managed schema (`V1`–`V3` covering users, exams, questions, rubric criteria, submissions, evaluations, criterion scores, and evaluation audit), the shared error/trace/pagination plumbing, validated configuration, the local infrastructure (Docker Compose), authentication (register, login, `/api/auth/me`, JWT, role-based access, login rate limiting), LLM and embedding clients behind interfaces (deterministic mocks and OpenAI-compatible client), exam/question/rubric-criterion management with ownership, student-safe views, embedding on save, submission API with idempotency and rate limiting, after-commit Redis stream publishing, pending submission reconciler, real database question submission guard, the Redis Streams worker (`StreamInitializer`, `EvalStreamConsumer`, `EvalRetryReclaimer`, `DlqPublisher`, `BackoffCalculator`), the ST-6 evaluation pipeline (`InjectionDetector`, `PromptBuilder`, `LlmResponseValidator`, `HybridScorer`, `ConfidenceCalculator`, `KeywordMatcher`, `CosineSimilarity`, `EvaluationService`, `EvaluationPersistenceService`, `EvaluationSummaryLookup`), the ST-7 teacher review queue, evaluation detail, override/confirm with optimistic locking and append-only audit trail, and the `mock`-profile `DemoDataLoader`.

**Planned:** analytics (ST-8), observability (ST-9), frontend (ST-10).

## 2. Package layout

Package by feature under `com.rubricai`. Dependencies run controller -> service -> repository. Entities never leave the service layer.

| Package | Purpose | State |
|---|---|---|
| `common.config` | Validated properties (`JwtProperties`, `CorsProperties`, `RateLimitProperties`, `SubmissionProperties`, `StreamProperties`, `WorkerProperties`, `ReconcilerProperties`, `ScoringProperties`, `SignalWeights`, `InjectionProperties`, `LlmProperties`), `Clock` bean | built |
| `common.error` | `ApiError`, `ApiErrorFactory`, `GlobalExceptionHandler`, `ApiException`, `NotFoundException`, `ConflictException`, `InvalidRequestException`, `UnprocessableEntityException` | built |
| `common.web` | `TraceIdFilter`, `PageResponse`, `PageRequests` | built |
| `common.ratelimit` | `RedisRateLimiter`, `RateLimitResult`, `RateLimitExceededException` | built |
| `common.validation` | `@Utf8MaxBytes`, `@HalfStep` | built |
| `auth.user`, `auth.dto`, `auth.service`, `auth.controller` | `User`, `Role`, `UserRepository`, `AuthService`, `AuthController`, request and response DTOs | built |
| `auth.security` | `JwtService`, `JwtAuthFilter`, `SecurityConfig`, `ApiSecurityErrorHandler`, `JwtSecretStartupCheck`, `AuthenticatedUser`, `IssuedToken`, `Ownership` | built |
| `exam` | `ExamAccess` (ownership lookups), `QuestionSubmissionGuard`, `Marks` | built |
| `exam.exam`, `exam.question`, `exam.rubric` | Entities, repositories, services, controllers and DTOs for exams, questions (plus `Keywords`) and criteria (plus `RubricService`) | built |
| `submission`, `submission.dto`, `submission.publish` | `Submission`, `SubmissionRepository`, `SubmissionService`, `SubmissionStatusService`, `SubmissionWorkItem`, `SubmissionEvaluationLookup`, `SubmissionEvaluationView`, `SubmissionController`, `DatabaseQuestionSubmissionGuard`, `EvalJobPublisher`, `SubmissionPublisherService`, `PendingSubmissionReconciler` | built |
| `evaluation` | `Evaluation`, `CriterionScore`, `EvaluationAudit`, `AuditAction`, `EvaluationStatus`, `EvaluationRepository`, `CriterionScoreRepository`, `EvaluationAuditRepository`, `EvaluationSummaryLookup` | built |
| `evaluation.worker` | `StreamInitializer`, `EvalStreamConsumer`, `EvalJobHandler`, `EvalRetryReclaimer`, `DlqPublisher`, `BackoffCalculator` | built |
| `evaluation.pipeline` | `EvaluationProcessor`, `EvaluationService`, `EvaluationPersistenceService`, `InjectionDetector`, `PromptBuilder`, `LlmResponseValidator` | built |
| `evaluation.scoring` | `HybridScorer`, `ConfidenceCalculator`, `KeywordMatcher`, `CosineSimilarity` | built |
| `evaluation.review` | `ReviewController`, `ReviewService`, `ReviewReasons`, review/override DTOs | built |
| `demo` | `DemoDataLoader` (`@Profile("mock")`, `rubricai.demo.seed=true`) | built |
| `evaluation.analytics` | Exam analytics | placeholder |
| `llm` | `LlmClient`, `EmbeddingClient`, `LlmRequest`, `LlmResult`, `EvaluationContext`, `TransientLlmException`, `PermanentLlmException` | built |
| `llm.mock` | `MockLlmClient`, `MockEmbeddingClient`, `MockText` (`@Profile("mock")`) | built |
| `llm.openai` | `OpenAiLlmClient`, `OpenAiEmbeddingClient`, `OpenAiHttp`, `OpenAiClientConfig`, `LlmStartupCheck` (`@Profile("!mock")`) | built |

Placeholder packages contain only a `package-info.java` so the agreed structure exists from the start.

## 3. Database and migrations

Flyway owns the schema. Hibernate runs with `ddl-auto=validate`, so a mapping that drifts from the migrations fails startup instead of silently altering the database. Since ST-1 the `User` entity is checked against the `users` table on every start.

V1 creates the `vector` extension, `users`, `exams`, `questions` and `rubric_criteria`. Later tables arrive with their feature (V2 submissions, V3 evaluations and audit, V4 indexes).

Decisions:
- **UUID primary keys** generated by the database (`gen_random_uuid()`), so ids are not guessable and can be created without a round trip.
- **Case-insensitive unique email** through a unique index on `lower(email)`. The application also lower-cases the email before saving, so the index is the safety net and not the only defence.
- **`vector(1536)`** for `questions.model_embedding`. The dimension is fixed in the migration, so the embedding model (and the mock) must produce exactly 1536 values. Changing models later needs a new migration and re-embedding.
- **Rubric sum rule is not a database constraint.** `sum(criteria.max_marks) == question.max_marks` cannot hold while criteria are inserted one at a time, so it is not enforced while editing. `RubricService.isComplete` reports it (ST-3) and submissions are refused with 422 until it holds (ST-4).
- **Cascade deletes are the database's job.** Questions reference exams, and criteria reference questions, with `ON DELETE CASCADE`. The entities have no collection mappings, so deleting an exam is one statement and Hibernate never loads the children.
- `open-in-view` is off so lazy loading cannot leak into the web layer.

## 4. Error handling and tracing

Every failure returns one body: `{timestamp, status, code, message, path, traceId, fieldErrors:[{field, message}]}`.

- `ApiErrorFactory` is the only place that builds an `ApiError`, so the two handlers that write error bodies (`GlobalExceptionHandler` and `ApiSecurityErrorHandler`) cannot drift apart.
- `GlobalExceptionHandler` maps validation errors and malformed requests to 400, `ApiException` subclasses to their own status, optimistic-lock failures to 409, unmapped paths to 404, and everything else to a generic 500.
- The 500 response never contains the exception message or a stack trace. The detail goes to the log together with the trace id, so support can correlate a user report with the log line.
- `TraceIdFilter` runs first. It reuses a client-supplied `X-Trace-Id` only if it is 1 to 64 characters of letters, digits and hyphens. Otherwise it generates a UUID. This stops a caller from injecting newlines or very long strings into the logs. The id is stored in the MDC, shown in every log line, returned in the `X-Trace-Id` response header and copied into `ApiError.traceId`. The MDC is cleared in a `finally` block because servlet threads are pooled.
- 401 and 403 are produced in two different layers, so they are handled twice (see section 5).

Pagination: lists return `PageResponse {content, page, size, totalElements, totalPages}`. The page size is capped at 100 by `spring.data.web.pageable.max-page-size`.

## 5. Authentication and security

### 5.1 Register and login

```
POST /api/auth/register  ->  AuthController -> AuthService -> UserRepository
POST /api/auth/login     ->  AuthController -> RedisRateLimiter -> AuthService -> JwtService
```

- **Register:** the email is validated and lower-cased (`Locale.ROOT`, so the Turkish locale cannot change the result). Whitespace around the email is rejected with 400, not silently trimmed, so what the user typed is what is stored. The password must be 8 to 72 UTF-8 bytes: BCrypt ignores everything after byte 72, so a longer password would be silently truncated and two different passwords could match. The password is hashed with BCrypt (per-password random salt). Success returns 201 with `id`, `email`, `role`, `createdAt` and never any password data. A duplicate email returns 409. Two simultaneous registrations of the same email are settled by the unique index, and the loser also gets 409.
- **Login:** returns `accessToken`, `tokenType` (`Bearer`), `expiresAt` and `role`. An unknown email and a wrong password return the same 401 with the same message, so the API cannot be used to find out which emails are registered. Login always performs exactly one BCrypt comparison, against a fixed dummy hash when the email is unknown, so the response time does not reveal it either.

### 5.2 JWT

- HS256, signed with `JWT_SECRET`. Claims: `sub` (user id), `role`, `iat`, `exp`. No email or other personal data, because a JWT is signed, not encrypted.
- Verification uses `verifyWith(SecretKey)`, which accepts only HMAC signatures. A token with `alg: none` or another algorithm is rejected, which closes algorithm-confusion attacks. A token without `exp`, `sub` or `role` is rejected too.
- `JwtService.parse` returns empty for every kind of problem (malformed, tampered, expired, missing claim). The caller cannot tell which, so responses never explain why a token was refused.
- The clock is an injected `Clock` bean, so expiry can be tested without sleeping.
- The role is trusted from the token until it expires, with no database lookup per request. This keeps requests cheap and the API stateless. The cost is that a role change or user removal only takes effect at expiry, so the TTL (`JWT_TTL_MINUTES`, default 60) is short. v2 has no way to change a role or delete a user, so this is accepted.
- **Fail-fast secret:** `JwtSecretStartupCheck` stops startup with `JWT_SECRET is too short (N characters). HS256 needs at least 32.` when the secret is missing or short. `JwtService` asks for this bean in its constructor so the clear message appears before jjwt's generic `WeakKeyException`. The check is off under the `test` profile, which uses a fixed test secret.

### 5.3 Request authentication and authorization

```
request -> TraceIdFilter -> CORS -> JwtAuthFilter -> authorization rules -> controller -> @PreAuthorize
```

- `JwtAuthFilter` reads `Authorization: Bearer <jwt>`. A valid token puts an `AuthenticatedUser(id, role)` and the authority `ROLE_<role>` in the security context. **It never rejects a request itself.** With no token or a bad one the request stays anonymous, and the rules decide. That keeps every 401 on one code path.
- `JwtAuthFilter` is intentionally not a Spring bean. A `Filter` bean is also registered as a plain servlet filter and would run twice. `SecurityConfig` creates it and adds it to the security chain only.
- Public paths: `/api/auth/**` and `/actuator/health`. Everything else requires authentication.
- Role rules are `@PreAuthorize("hasRole('TEACHER')")` or `hasRole('STUDENT')` on controllers (`@EnableMethodSecurity`), next to the code they protect.
- The session policy is stateless and CSRF protection is off. CSRF defends cookie-based sessions. We use no cookies, and the token travels in a header that another site cannot make the browser attach. HTTP Basic, form login and logout are disabled. Spring Boot's auto-generated default user is excluded (`UserDetailsServiceAutoConfiguration`) so no random password is printed at startup.
- **Why 401 and 403 are handled twice.** A failure in the filter chain (no token on a protected path) is reported to `ApiSecurityErrorHandler`, which writes the `ApiError` JSON directly. A `@PreAuthorize` failure is thrown from inside the controller call, so it reaches `GlobalExceptionHandler` as an `AccessDeniedException` (403) or `AuthenticationException` (401) instead. Both use `ApiErrorFactory`, so the body is identical: 401 `UNAUTHORIZED` ("Authentication is required") and 403 `FORBIDDEN`, each with the trace id.
- **CORS** allows only the single `FRONTEND_ORIGIN` (default `http://localhost:5173`). A wildcard or blank value fails startup. Methods are GET, POST, PUT, DELETE and OPTIONS. Credentials are off. `X-Trace-Id` and `Retry-After` are exposed so browser code can read them.

### 5.4 Login rate limiting

- Limit: 5 attempts per 60 seconds per client, set in `application.yml` (`rubricai.rate-limit.login`). Both numbers are configurable.
- Key: `rl:login:<remoteAddr>:<sha256(email)>`. The email is hashed so raw emails are not stored in Redis, and it is lower-cased first so changing the case of the email does not reset the counter. Keying by IP and email stops one client hammering one account without letting one attacker lock out a user from everywhere.
- `X-Forwarded-For` is ignored on purpose. A client can set that header to anything, which would let an attacker pick a fresh key for every attempt. Revisit this when a trusted reverse proxy is in front.
- `RedisRateLimiter.tryAcquire(key, max, window)` runs one Lua script: `INCR`, then `PEXPIRE` when the counter is new or has lost its expiry. A Lua script is atomic in Redis, so two concurrent requests cannot both pass the limit, and a crash between the two commands cannot leave a key that never expires.
- It is a fixed window, so a client can make up to 2x the limit across a window boundary. This is acceptable for brute-force protection and much simpler than a sliding window.
- **Fails closed.** If Redis is unreachable the limiter throws and the login request fails with a generic 500. Failing open would turn a Redis outage into a free brute-force window. This path is not covered by an automated test yet.
- Over the limit: 429 with `Retry-After` (seconds until the window ends, at least 1) and an `ApiError` body, raised as `RateLimitExceededException`. Every attempt counts, successful or not. The limiter is generic, so ST-4 can reuse it for submissions.

## 6. Configuration

Everything comes from environment variables (see `.env.example`). Properties classes are validated at startup, so a bad value stops the app with a clear message.

| Setting | Rule |
|---|---|
| `JWT_SECRET` | Required, at least 32 characters. There is deliberately no default. |
| `JWT_TTL_MINUTES` | At least 1 (default 60). |
| `FRONTEND_ORIGIN` | The single allowed CORS origin (default `http://localhost:5173`). A wildcard or blank value fails startup. |
| `rubricai.rate-limit.login` | `max-attempts` (default 5) and `window-seconds` (default 60), set in `application.yml`. Both at least 1. |
| `CONFIDENCE_THRESHOLD` | 0 to 1 (default 0.65). |
| `GAP_THRESHOLD` | 0 to 1 (default 0.35). |
| `SIGNAL_WEIGHTS` | `semantic=<w>,keyword=<w>`, both non-negative, summing to 1 (default `semantic=0.67,keyword=0.33`). Unknown, missing or duplicate keys fail startup. |
| `LLM_PROVIDER` | Must be `openai` (default). It means "an OpenAI-compatible API", not a vendor. Anything else fails startup. |
| `LLM_BASE_URL` | Default `https://api.openai.com/v1`. Must not be blank. Trailing slashes are removed. |
| `LLM_API_KEY`, `LLM_MODEL`, `EMBEDDING_MODEL` | No defaults. Blank fails startup outside the `mock` and `test` profiles. |
| `EMBEDDING_DIMENSION` | At least 1 (default 1536). Must equal `vector(N)` in the migration; a test compares the default with V1. |
| `rubricai.llm.connect-timeout`, `read-timeout` | 5s and 60s, set in `application.yml`. |

`SIGNAL_WEIGHTS` is parsed once at startup (`SignalWeights.parse`) so a typo fails at boot and not on the first student submission. The scoring logic that uses these values is ST-6.

For local runs the backend also reads a git-ignored `.env` file, so the same file serves Docker Compose and `spring-boot:run`. Real environment variables win over it.

Profiles:
- **default**: real infrastructure from environment variables.
- **mock**: selects the deterministic `MockLlmClient` and `MockEmbeddingClient`. No API key is needed and the real clients and `LlmStartupCheck` are not created.
- **test**: used by the test suite. A fixed test-only JWT secret is set; the database and Redis come from Testcontainers. It also enables `SecurityTestController` (two role-restricted endpoints used only by tests) and shortens the login rate-limit window to 6 seconds so the window reset can be tested.

## 7. Local infrastructure

`docker-compose.yml` runs `pgvector/pgvector:pg16` and `redis:7`, both with healthchecks (`pg_isready`, `redis-cli ping`). Ports are published on `127.0.0.1` only, so the development database is not reachable from the network. `POSTGRES_PORT` lets a developer move the host port when 5432 is taken, for example by a local PostgreSQL install. The backend runs on the host for now; a compose service is added in a later sub-task.

## 8. Testing approach

- `AbstractIntegrationTest` starts PostgreSQL (pgvector image) and Redis once per JVM and shares them across test classes. Containers start in a static block and are removed by the Testcontainers reaper on exit. It also configures MockMvc, so API tests run the full security filter chain without a network port.
- `ApplicationSmokeTest` checks that the context starts, Flyway V1 succeeded, the `vector` extension and the four tables exist, the `text[]` and `vector(1536)` columns round-trip, `/actuator/health` is UP, and errors use the single format with the trace id behaving as designed.
- `PropertiesValidationTest` needs no containers. It checks that bad JWT, CORS, rate-limit, threshold and `SIGNAL_WEIGHTS` values fail startup.
- `AuthApiTest` covers register (success, duplicate in any letter case, invalid email, short and over-long password) and login (success, wrong password, unknown email with an identical 401 body), and checks that the password hash never appears in any response.
- `LoginRateLimitTest` checks that the 6th attempt returns 429 with `Retry-After` and the `ApiError` body, that successful logins also count, that the counter resets after the window, that other emails are not affected, that email case and unknown emails cannot dodge the limit, and that a forged `X-Forwarded-For` does not bypass it.
- `SecurityMatrixTest` checks no token, a tampered token, an expired token, a token signed with another key, `alg: none`, and a token with no expiry or a bad role (all 401 in the `ApiError` format), a student on a teacher endpoint and a teacher on a student endpoint (403), the right role getting 200, and the CORS rules.
- `JwtServiceTest` needs no container. It checks the round trip, that the reported expiry equals the token expiry, acceptance until expiry and rejection after it, garbage input, a token from a different secret, and the startup secret check (missing, blank, short, exactly 32 characters). `SecurityMatrixTest` covers `alg: none`, a missing expiry and a missing or unknown role.
- `RedisRateLimiterTest` checks the limiter against a real Redis: the limit, key isolation, window reset, that blocked attempts do not extend the window, that a key without an expiry is repaired, and that concurrent callers never exceed the limit.

## 8a. Exam, question and rubric management (ST-3)

```
Controller (@PreAuthorize role) -> Service -> ExamAccess (load + ownership) -> Repository
                                          \-> QuestionSubmissionGuard (409 locks)
                                          \-> EmbeddingClient (question create / model answer change)
```

### Endpoints

| Path | Teacher | Student |
|---|---|---|
| `GET /api/exams` | own exams, full DTO | all exams, `{id, title}` |
| `POST /api/exams`, `PUT /api/exams/{id}`, `DELETE /api/exams/{id}` | owner only (201 / 200 / 204) | 403 |
| `GET /api/exams/{id}` | owner, full DTO | `{id, title}` |
| `GET /api/exams/{id}/questions` | owner, full DTO | `{id, text, maxMarks}` |
| `POST /api/exams/{id}/questions` | owner (201) | 403 |
| `GET /api/questions/{id}` | owner, full DTO | `{id, text, maxMarks}` |
| `PUT /api/questions/{id}`, `DELETE /api/questions/{id}` | owner | 403 |
| `GET/POST /api/questions/{id}/criteria`, `PUT/DELETE .../criteria/{criterionId}` | owner | 403 |

Lists return `PageResponse`, size capped at 100, sorted by `position` (exams: newest first). The sort is fixed by the endpoint. A client `sort=` parameter is ignored, so nobody can order by, or crash on, an entity field such as the embedding.

### Ownership: 404 for someone else's, 403 for the wrong role
- **Wrong role -> 403.** Decided first, by `@PreAuthorize`, before any database lookup. A student gets 403 even for an id that does not exist.
- **Not yours -> 404.** `ExamAccess` loads an exam or question and compares the exam's `teacher_id` with the caller, using `Ownership.requireOwner`. A missing resource and someone else's resource throw the same exception with the same message, so ids cannot be probed. A question is owned by the teacher of its exam. Criteria are always looked up by `(criterionId, questionId)`, so a criterion id from a different question is also a 404.
- **Ownership comes before the submission lock.** A stranger gets 404 even when the question has submissions. Otherwise the 409 would reveal that someone has answered it.
- Every teacher operation goes through `ExamAccess`, so a new endpoint cannot forget the check. ST-4 and later reuse it.

### Student views never carry the answer key
Each of exam and question has two response records behind a sealed interface (`ExamView`, `QuestionView`): the teacher record and a public one. The public question record has exactly `id`, `text` and `maxMarks`. Adding a field to it is a deliberate act. The embedding is not in any DTO, so no response contains it. Entities never leave the service layer, and `Question.toString()` prints only the id so the answer key and the vector cannot reach a log. A test parses every student response and asserts no field named like `modelAnswer`, `keywords` or `embedding` appears at any depth, and that the secret values themselves are absent from the raw text.

### Validation
- `maxMarks` (question and criterion): greater than 0, a multiple of 0.5 (`@HalfStep`, exact `BigDecimal` arithmetic) and at most 1000. Stored as `numeric(5,1)`.
- A criterion cannot be worth more than its question (400 on `maxMarks`), and a question's marks cannot drop below its largest criterion. Both are checked under the question's row lock.
- Keywords (`Keywords.normalize`): trim, drop blanks and nulls, de-duplicate ignoring case (first spelling wins, `Locale.ROOT`), then require at most 30 distinct entries of at most 100 characters. The limits apply after normalising, so padding and repeats do not count against the teacher.
- Lengths: exam title 200, question text 5000, model answer 10000, criterion description 1000. Failures are 400 with `fieldErrors`. Rules that need data or normalisation use `InvalidRequestException`, which produces the same body as bean validation.

### Rubric completeness
`RubricService.isComplete(questionId)` is true when `sum(criteria.maxMarks) == question.maxMarks` (compared with `compareTo`, so 10 equals 10.0). It is never enforced while a teacher is adding criteria, because the sum is only right after the last one. The teacher's question DTO carries `rubricComplete` and `rubricMarksTotal`. A question list computes the totals for the whole page with one grouped query. ST-4 calls `isComplete` to answer 422.

### Submission lock
`QuestionSubmissionGuard` (`hasSubmissions(questionId)`, `hasSubmissionsForExam(examId)`) is the seam to ST-4, which creates the `submissions` table. Until then `DefaultQuestionSubmissionGuard` always answers false. When it answers true: delete exam, delete question and create, update or delete criterion return 409, and updating a question returns 409 if its text or marks change. A change to the model answer or keywords is allowed, because the answer key does not alter what students were asked. ST-4 replaces the default (and must delete it, otherwise two beans implement the interface).

### Embedding on save
- `model_embedding` is computed from the model answer on create, and on update only when the model answer changed (an exact string comparison). It is not recomputed for a title, text, marks or keyword change.
- The embedding call is a slow network call, so it runs **before** the database transaction opens. No connection and no row lock is held while waiting for the provider. For that reason `QuestionService` opens its transactions with `TransactionTemplate` and not `@Transactional`.
- **A failure never loses the teacher's work.** Any `RuntimeException` from the client (transient, permanent or unexpected) is caught. The question is saved with a null embedding, and the worker computes it on demand later (ST-6). On update the stale vector is cleared too, because it would describe the old answer. One WARN line is logged that contains only the exception class name. It does not include the exception message (a provider may echo the text) or the question or answer. A test makes the client throw a message that contains both secrets and checks neither is logged.
- The request is validated and ownership is checked first, so a bad or foreign request costs no embedding call.
- **Mapping:** `float[]` with `@JdbcTypeCode(SqlTypes.VECTOR)` and `@Array(length = 1536)` (the `hibernate-vector` module, no custom converter). `Question.EMBEDDING_DIMENSION` is the same 1536 as the V1 column and `EMBEDDING_DIMENSION`. `keywords` uses Hibernate's array type for `text[]`.

### Concurrency
Writes to a question or its criteria take `SELECT ... FOR UPDATE` on the question row (`requireOwnedQuestionLocked`), and creating a question locks the exam row. This keeps "next position = max + 1" unique and stops the "does it have submissions?" check from racing with the write that follows it. Positions are not reused after a delete. There is no multi-threaded test for this yet.

### Tests
All use the `mock` profile (`AbstractExamTest`) with a Mockito mock for the submission guard and a Mockito spy on the embedding client. Every test registers fresh users, so none cleans the database.
- `OwnershipTest`: another teacher gets 404 on every id endpoint, nothing changes, foreign and missing look identical, a foreign criterion id is 404, and a stranger gets 404 before 409.
- `AccessMatrixTest`: 401 on every endpoint without a token, 403 for a student on every teacher-only endpoint (including ids that do not exist), 200 for both roles on the shared reads. No student-only endpoint exists before ST-4, so the "teacher on a student-only endpoint" case uses the test-profile endpoint.
- `ValidationTest`: marks (0, negatives, 0.25, 2.3 rejected; 0.5, 1, 99.5 accepted), criterion cap, keyword normalising and limits, text limits, malformed JSON.
- `AnswerKeyLeakTest`: field names at every depth and raw secret values, for students and for the embedding in every response.
- `SubmissionLockTest`: a stub guard answering true produces 409 for each locked operation, a stranger is not told, answer-key edits still work.
- `EmbeddingTest`: refresh on model-answer change, no refresh for title or other edits, failed embedding saves a null vector (create and update, all exception kinds), log content, no embedding call for rejected requests.
- `RubricCompleteTest`: `rubricComplete` flips as criteria are added, edited and removed, also on question marks change.
- `ExamLifecycleTest`: positions, ordering, own-versus-all lists, cascade delete.
- `PaginationTest`: the cap at 100 on every list, paging, fixed sort.
- `QuestionMappingTest`: vector and `text[]` round trip through Hibernate against real pgvector.

## 8b. Submission API and job publishing (ST-4)

```
Student -> POST /api/submissions (Idempotency-Key) -> SubmissionController -> SubmissionService
                                                                |
                                                      1. Rate limit check (Redis, rl:submission:<studentId>)
                                                      2. Validate Idempotency-Key header & answer length
                                                      3. Pre-check existing (studentId, idempotencyKey)
                                                      4. Semantic validation (question exists 404, rubric complete 422)
                                                      5. Insert PENDING in DB tx (unique constraint handles race)
                                                      6. After-commit synchronization -> EvalJobPublisher (XADD eval.jobs)
                                                      7. On XADD success -> mark published_at = now()
                                                         (If Redis down -> leave published_at null, reconciler picks up)
```

### Endpoints

| Path | Student | Teacher | Notes |
|---|---|---|---|
| `POST /api/submissions` | 202 Accepted + `Location` | 403 | Requires `Idempotency-Key` header (1–100 printable chars). Rate limited (10/min default). |
| `GET /api/submissions` | 200 PageResponse | 403 | Own submissions only, newest first (`createdAt` desc). Paged. |
| `GET /api/submissions/{id}` | 200 DTO (or 404) | 403 | Own submission only. Another student's submission returns 404 (does not leak existence). |

### Idempotency and Race Safety
- Every submission requires the `Idempotency-Key` header (1 to 100 printable ASCII characters, regex `^[ -~]{1,100}$`).
- **Replays:** If a record already exists with the same `(student_id, idempotency_key)`:
  - If `questionId` and `answerText` match: returns the original submission (`202 Accepted` with existing `id`, `status: PENDING`, `Location: /api/submissions/{id}`). No duplicate entry is published to Redis.
  - If `questionId` or `answerText` differs: returns `409 Conflict`.
- **Concurrent Requests:** The database unique constraint `uk_submissions_student_idempotency` guards against race conditions. If concurrent requests pass the pre-check, only one insert succeeds. The losing transaction catches `DataIntegrityViolationException`, queries the existing row, and returns it. The loser's `afterCommit` hook is never registered, so only one job is published to Redis.

### Semantic Validation
- Question existence: checked via `RubricService.isComplete(questionId)`. If the question does not exist, `Ownership.notFound("Question")` throws `404`.
- Rubric completeness: `RubricService.isComplete(questionId)` must be `true` (`sum(criteria.maxMarks) == question.maxMarks`). If `false`, returns `422 Unprocessable Entity` (`INCOMPLETE_RUBRIC`).

### Redis Stream Publishing and Reconciler
- `EvalJobPublisher` sends jobs to `eval.jobs` with fields: `submissionId`, `enqueuedAt`, and `traceId`. It trims the stream using `MAXLEN ~` from configuration (`rubricai.stream.max-len`).
- **After-Commit Publishing:** The publisher is called only after the database transaction commits via Spring's `TransactionSynchronizationManager.registerSynchronization.afterCommit()`.
- **Failure Handling:** If Redis is down or unreachable during publish:
  - A warning is logged without exposing the student answer text or sensitive details.
  - The HTTP request still returns `202 Accepted`.
  - The database row has `published_at = null`.
- **`PendingSubmissionReconciler`:** A scheduled background task runs periodically (`rubricai.reconciler.fixed-delay-ms`, default 10s). It queries submissions in `PENDING` where `published_at IS NULL` and `created_at <= now() - ageThresholdSeconds` (default 30s). When found, it republishes them to Redis and sets `published_at`. Can be toggled with `rubricai.reconciler.scheduler-enabled`.

### Rate Limiting
- Submissions are rate limited per student ID using `RedisRateLimiter` with key `rl:submission:<studentId>`.
- Default: 10 submissions per 60 seconds (`rubricai.rate-limit.submission.max-attempts` and `window-seconds`).
- Exceeding the limit throws `RateLimitExceededException` (HTTP `429 Too Many Requests` with `Retry-After` header).

### Real Question Submission Guard
- `DatabaseQuestionSubmissionGuard` implements `QuestionSubmissionGuard` using `SubmissionRepository` (`existsByQuestionId` and `existsForExam`).
- Once a submission exists for a question or exam, modifications to exam structure, criteria, and question text/marks are rejected with `409 Conflict`.

### Tests
- `SubmissionApiTest`:
  - 202 contract, Location header, response structure.
  - Idempotency replay returns same ID and keeps Redis stream length at 1.
  - 10 concurrent threads with same key result in exactly 1 row in DB and 1 job in Redis stream.
  - Different students using same key are independent.
  - Same key with changed question/answer returns 409 Conflict.
  - Missing or invalid `Idempotency-Key` header returns 400.
  - Blank or oversized `answerText` returns 400.
  - Incomplete rubric returns 422. Unknown question returns 404.
  - Role checks: teacher returns 403, unauthenticated returns 401.
  - Student B reading student A's submission returns 404.
  - GET `/api/submissions` returns only own submissions, newest first, paginated.
  - Rate limiting: 11th request in window returns 429 with `Retry-After`.
- `SubmissionPublishAndReconcileTest`:
  - When Redis publish fails post-commit, `published_at` remains null.
  - After Redis recovers, reconciler finds aged pending submissions, publishes to stream, and sets `published_at`.
  - Subsequent reconciler runs publish 0.
- `DatabaseQuestionSubmissionGuardTest`:
  - Real guard integration with database: prevents exam/question deletes and rubric edits once a submission exists.

## 8c. Stream worker, retry and DLQ (ST-5)

```
eval.jobs --(XREADGROUP >)--> EvalStreamConsumer --(bounded pool)--> EvalJobHandler
                                    ^                                     |
                                    | (same pool)                         +-- 1. findStatus (DONE/FAILED -> XACK, missing -> DLQ)
EvalRetryReclaimer --(XPENDING + XCLAIM)--+                               +-- 2. markProcessing(attempts = deliveryCount)
                                                                          +-- 3. Tx: EvaluationProcessor.process + markDone
                                                                          +-- 4. post-commit XACK (or transient leave pending / DLQ on permanent or max attempts)
```

### Startup, consumer identity, and processor wiring
- **`StreamInitializer`** implements `SmartLifecycle` at phase `Integer.MAX_VALUE - 100` (before `EvalStreamConsumer` at `Integer.MAX_VALUE`) and runs `XGROUP CREATE eval.jobs eval-workers 0-0 MKSTREAM`, tolerating `BUSYGROUP`.
- **`WorkerProperties`** (`rubricai.worker.*`) configures `enabled` (default `true`; `false` in `application-test.yml`), `consumerName` (defaults to `<hostname>-<uuid>` per JVM), `batchSize`, `blockTimeoutMs`, `poolSize`, `maxAttempts` (default 3), `backoffBaseMs` (default 2000), `backoffCapMs` (default 60000), `reclaimIntervalMs` (default 1000), and `orphanIdleMs` (default 120000).
- **`EvaluationProcessor`:** `EvaluationProcessor.process(UUID submissionId)` decouples the stream worker (ST-5) from the grading pipeline (`EvaluationService` in ST-6). `EvalJobHandler` runs `processor.process(submissionId)` outside any database transaction so Hikari connections are never held across LLM/embedding network I/O.
- **Package boundary:** `SubmissionStatusService` in `com.rubricai.submission` exposes conditional `UPDATE ... WHERE status IN (...)` transitions and `SubmissionWorkItem` snapshots so `evaluation` calls `submission` without creating a dependency cycle. `SubmissionEvaluationLookup` allows `submission` reads to attach student-safe `SubmissionEvaluationView` summaries implemented in `evaluation`.

### Exact delivery counting (guaranteeing at most `maxAttempts` total attempts)
- **Initial delivery (`XREADGROUP ... >`):** Redis places the new entry in the consumer's PEL with delivery count `1`. `EvalStreamConsumer` dispatches it with `attemptNumber = 1`.
- **Reclaim (`XPENDING` extended + `XCLAIM`):** `EvalRetryReclaimer` inspects `PendingMessage.getTotalDeliveryCount()` (`priorDeliveries`) from `XPENDING`.
  - If `priorDeliveries < maxAttempts` and `idle >= requiredIdle`, `XCLAIM` atomically transfers ownership and **increments the Redis PEL delivery count by 1** (`nextAttempt = priorDeliveries + 1`), and only proceeds if `XCLAIM` returns the entry (preventing two workers from double-claiming).
  - If `priorDeliveries >= maxAttempts` (for example, a worker crashed during attempt 3 before DLQing/acking), `EvalRetryReclaimer` passes `attemptNumber = maxAttempts + 1`, and `EvalJobHandler` sends the entry straight to `eval.dlq` + `FAILED` + `XACK` **without** invoking `EvaluationProcessor` a 4th time.
- **In-flight guard:** `EvalStreamConsumer` tracks active `RecordId`s in `inFlight`. `EvalRetryReclaimer` skips any `inFlight` entry so slow jobs are never reclaimed mid-execution inside the same JVM.

### Backoff, orphan reclaim, and failure routing (no blocking sleeps)
- **Backoff (`BackoffCalculator`):** `min(backoffCapMs, backoffBaseMs * 2^(deliveryCount - 1))` (default: 2s after attempt 1, 4s after attempt 2). Timing comes exclusively from Redis PEL idle time checked by the scheduled reclaimer—never `Thread.sleep`.
- **Orphan crash recovery:** Entries owned by a different consumer require `idle >= max(orphanIdleMs, backoff(deliveryCount))` (default `orphanIdleMs` = 120s) before `XCLAIM`.
- **Permanent failures** (`PermanentLlmException`, `NotFoundException`, `UnprocessableEntityException`, missing submission, malformed payload) go straight to `eval.dlq` (`XADD ... MAXLEN ~`), transition the submission to `FAILED` with a 500-char truncated `failure_reason` (no answer text), and `XACK` the original entry.
- **Transient failures** (`TransientLlmException` and unexpected runtime exceptions) record the truncated `failure_reason`:
  - If `attemptNumber < maxAttempts`: do **not** `XACK`, leaving the entry pending in the PEL.
  - If `attemptNumber >= maxAttempts`: publish to `eval.dlq` (`submissionId`, `attempts`, `lastError`, `failedAt`, `originalEntryId`), mark submission `FAILED`, and `XACK`.
- **Graceful shutdown (`SmartLifecycle`):** `EvalStreamConsumer.stop()` flips `running = false`, wakes/waits for the reader loop to stop issuing `XREADGROUP`, shuts down the bounded `ThreadPoolExecutor` and awaits completion of all in-flight jobs, leaving unacked entries pending in the PEL.

### Tests
- `BackoffCalculatorTest`: exponential progression, cap, overflow safety, invalid arguments.
- `PropertiesValidationTest`: validates `StreamProperties` and `WorkerProperties` including `<hostname>-<uuid>` default consumer name.
- `StreamWorkerIntegrationTest`: happy path (`DONE` + empty PEL), growing retry gaps with Awaitility, fail-once-then-succeed (`attempts = 2`), DLQ after 3 transient failures (all 5 DLQ fields + 500-char truncation + acked original), permanent errors straight to DLQ on attempt 1, crash recovery after orphan idle time, duplicate delivery idempotency, and `StreamInitializer` idempotency.
- `WorkerDisabledTest`: `rubricai.worker.enabled=false` performs no consumption.
- `WorkerGracefulShutdownTest`: `stop()` stops reading, waits for the in-flight job to finish, and leaves unacked jobs pending.

## 8d. Evaluation pipeline and hybrid scoring (ST-6)

```
EvalJobHandler -> EvaluationService.evaluate(submissionId)  [NO outer transaction]
                    |-- 1. existsBySubmissionId -> return early (idempotent)
                    |-- 2. load SubmissionWorkItem, Question, RubricCriteria (404 / 422 on missing/incomplete)
                    |-- 3. InjectionDetector (NFKC + \p{Cf} stripped + configured regexes)
                    |-- 4. EmbeddingClient.embed(answer) + on-demand model embedding if null -> CosineSimilarity + KeywordMatcher
                    |-- 5. PromptBuilder (nonce delimiter + UNTRUSTED DATA) -> LlmClient -> LlmResponseValidator (max 1 repair retry)
                    |-- 6. HybridScorer + ConfidenceCalculator -> status (AUTO_APPROVED | NEEDS_REVIEW)
                    '-- 7. EvaluationPersistenceService.persist(...) [ONE transaction: Evaluation + CriterionScores + injection_flag + optional modelEmbedding + DONE]
                           (catches DataIntegrityViolationException on uk_evaluations_submission and returns normally)
```

### Design decisions
- **Connection-pool protection:** `EvaluationService.evaluate` is intentionally non-transactional so slow embedding and LLM calls never pin a Hikari database connection. Only `EvaluationPersistenceService.persist` (a separate Spring bean to avoid self-invocation) opens a short write transaction after all network I/O has finished.
- **Immutability & score integrity:** `Evaluation` and `CriterionScore` expose no setters for `totalAiScore`, `aiScore`, or validating signals. `total_ai_score` is always the exact sum of the LLM's criterion scores; embedding cosine similarity and keyword coverage only feed `signal_ratio`, `gap`, and `confidence`.
- **Injection isolation:** `InjectionProperties` compiles regex patterns eagerly at startup. `InjectionDetector` normalises Unicode with NFKC and strips invisible `\p{Cf}` characters before matching, while avoiding false positives on benign prose containing "instructions". `PromptBuilder` isolates the answer with a per-request 16-hex-char random nonce (`<<<STUDENT_ANSWER_<nonce>>>>`) and instructs the model never to quote or reveal the model answer or keywords in justifications.
- **Two-tier validation & repair retry:** `LlmResponseValidator` enforces hard rules (JSON schema, exact criterion coverage, `[0, maxMarks]`, `0.5`-step grid without silent clamping, `[0, 1]` confidence, non-blank justification) and soft verbatim-evidence checks (NFKC + whitespace normalised). Any error triggers at most one repair retry. Persistent hard failures throw a fixed-message `TransientLlmException` (never logging raw LLM output or student answer text) for ST-5 retry/DLQ; persistent evidence mismatches null the offending `evidence` and subtract `0.1` per unverified criterion from `confidence`.
- **Exception truncation & privacy:** Exception messages recorded to `submissions.failure_reason`, logged by `EvalJobHandler`, or written to `eval.dlq` by `DlqPublisher` are single-line sanitized and truncated to 300 characters (`SubmissionStatusService.sanitizeAndTruncate`). `SubmissionWorkItem`, `LlmRequest`, `EvaluationContext`, `Evaluation`, and `CriterionScore` omit answer text from `toString()`.
- **Student visibility:** `EvaluationSummaryLookup` maps `AUTO_APPROVED`/`REVIEWED` evaluations into `SubmissionEvaluationView` (`status`, `totalFinalScore`, `maxMarks`, per-criterion `finalScore`, `justification`, `evidence`), hides all scores and criteria when `NEEDS_REVIEW`, and never exposes `modelAnswer`, `keywords`, embeddings, or internal signals.

## 8e. Review queue, override, audit and demo seed (ST-7)

- **Review queue (`GET /api/reviews`):** `TEACHER` only; filters `NEEDS_REVIEW` rows to exams owned by the caller (with optional `examId` ownership check returning 404 for foreign/missing exams), sorted `confidence ASC, createdAt ASC`. Reason codes (`LOW_CONFIDENCE`, `LARGE_GAP`, `INJECTION_SUSPECTED`) are derived using `ScoringProperties` thresholds.
- **Evaluation detail (`GET /api/evaluations/{id}`):** Verifies exam ownership via `Evaluation -> Submission -> Question -> Exam` (404 for missing or foreign). Returns answer text, teacher-only `modelAnswer`, per-criterion AI/final scores, validating signals (`expectedRatio` + thresholds), `version`, and chronological `evaluation_audit` entries.
- **Override / confirm (`PUT /api/evaluations/{id}/override`):** Validates `request.version()` against `Evaluation.getVersion()` (stale version throws `ObjectOptimisticLockingFailureException` -> 409 `OPTIMISTIC_LOCK`). Empty/omitted `criteria` confirms as-is (`CONFIRM`, idempotent when already `REVIEWED` so repeated confirms never insert duplicate audit rows). Non-empty `criteria` validates bounds and 0.5 step, updates only `CriterionScore.finalScore`, recomputes `totalFinalScore` server-side, sets `REVIEWED`, and appends `OVERRIDE` audit rows without ever touching `aiScore` or `totalAiScore`.
- **Current user & CORS:** `GET /api/auth/me` returns `{id, email, role}` for any authenticated user (401 when unauthenticated). CORS allows `GET`, `POST`, `PUT`, `PATCH`, `DELETE`, `OPTIONS` and `Authorization`, `Content-Type`, `Idempotency-Key`, `X-Trace-Id` from `FRONTEND_ORIGIN`.
- **`DemoDataLoader`:** Active only under `@Profile("mock")` with `rubricai.demo.seed=true`, idempotent on `teacher@rubricai.demo`, and executes 8 submissions through `EvaluationService.evaluate(...)` without logging credentials.

## 9. LLM abstraction (ST-2)

The rest of the system talks to two interfaces and never to a vendor:

```
EvaluationService (ST-6) -> LlmClient.evaluate(LlmRequest)  -> LlmResult(rawOutput)
                         -> EmbeddingClient.embed(text)     -> float[dimension()]
                                   |                                  |
              @Profile("mock")   MockLlmClient / MockEmbeddingClient   (deterministic, no network)
              @Profile("!mock")  OpenAiLlmClient / OpenAiEmbeddingClient -> OpenAiHttp -> RestClient
```

### 9.1 Contract
- **The client returns the model's text and nothing else.** `LlmResult` holds a raw string. Parsing, schema validation, score-range and evidence checks and the repair retry belong to `LlmResponseValidator` (ST-6). Keeping them out of the client means the mock and the real client can be validated by the same code, and a bad real answer is a validator concern and not an HTTP concern.
- **`LlmRequest(systemPrompt, userPrompt, EvaluationContext)`.** The real client sends only the two prompts. `EvaluationContext` (question text, criteria with id, description and max marks, answer text) exists only so the mock can produce a rubric-shaped answer without parsing prompt text. The real client ignores it, so it is never sent to a provider.
- **Two exception types carry the retry decision.** `TransientLlmException` means a retry may work (the worker retries with backoff, ST-5). `PermanentLlmException` means it cannot (the worker goes straight to the DLQ). Callers never inspect HTTP codes.
- **Nothing sensitive in messages or `toString()`.** Exception messages are fixed phrases plus a status code. `LlmRequest`, `LlmResult` and `EvaluationContext` print a redacted form, and `LlmProperties.toString()` hides the API key. A student answer and a key therefore cannot reach a log by accident.

### 9.2 Real client (OpenAI-compatible)
- `POST {LLM_BASE_URL}/chat/completions` with `temperature 0` and `response_format = json_object`, and `POST {base}/embeddings` with the `dimensions` parameter. The message content (or the vector) is returned as received.
- One Spring `RestClient` is shared. It is built on the JDK `HttpClient` with HTTP/1.1, the configured connect and read timeouts and **redirects disabled**. A redirect would re-send the `Authorization` header to whatever host the response names, so a 3xx is treated as a wrong base URL instead.
- Error mapping, all in `OpenAiHttp`:

| Situation | Result |
|---|---|
| Timeout, connection failure, I/O error | transient |
| HTTP 408, 429, any 5xx | transient |
| 2xx with an unreadable or empty body, no message content, no or malformed embedding | transient (the model may answer properly next time) |
| HTTP 400, 401, 403, 404, other 4xx, 3xx | permanent |
| Embedding length different from `dimension()` | permanent (a model/dimension mismatch cannot be fixed by retrying, and a wrong size would fail on insert into `vector(N)` or corrupt cosine similarity) |

- **The provider's response body is never put into an exception.** Providers echo parts of the key or the prompt in error text, so only the status code is reported, and the original HTTP exception is not kept as a cause.
- **No retry inside the client.** Retrying belongs to the stream worker, which already has backoff, attempt counting and the DLQ. A second retry layer would multiply attempts and hide failures.
- **Startup check.** `LlmStartupCheck` fails with a message that names the variable (never its value) when `LLM_PROVIDER` is not `openai` or `LLM_API_KEY`, `LLM_MODEL` or `EMBEDDING_MODEL` is blank. It is off under `mock` and `test`. The real client beans are only excluded by the `mock` profile, so under `test` they exist with a blank key. Tests that need an `LlmClient` must use `mock` or supply a stub bean.

### 9.3 Mocks (`mock` profile)
- **`MockEmbeddingClient`:** feature hashing. Each lower-cased word is hashed (FNV-1a, which is fixed by definition, so results do not depend on the JVM) to one of `EMBEDDING_DIMENSION` slots with a +1 or -1 sign, then the vector is L2-normalised. Texts that share words have a high cosine, unrelated texts about 0, and identical texts exactly 1. It measures word overlap, not meaning. Text without any word maps to one fixed unit vector, so there is never a zero vector.
- **`MockLlmClient`:** per criterion, the share of significant words of the description (3+ letters, no stop words) found in the answer, times the criterion max, rounded to the nearest 0.5. If rounding overshoots a max that is not a multiple of 0.5, the score steps down so it stays on the 0.5 grid. Evidence is the answer's sentence with the most matched words, copied verbatim and cut at 300 characters (a prefix of a verbatim sentence is still verbatim), or `null` at score 0. Default confidence is 0.85.
- **Trigger markers**, matched exactly and case-sensitively in the answer text, to demonstrate failure paths without a key: `[[mock:fail-transient]]` throws `TransientLlmException`; `[[mock:fail-permanent]]` throws `PermanentLlmException`; `[[mock:invalid-json]]` returns non-JSON; `[[mock:low-confidence]]` sets confidence 0.3; `[[mock:bad-evidence]]` gives every criterion a quote that is not in the answer. Checked in that order, the last two combine. The markers exist only in the mock, so they cannot affect production behaviour.

### 9.4 Tests
- `MockEmbeddingClientTest` and `MockLlmClientTest` need no Spring and no network: determinism across instances, dimension, unit length (including empty and non-ASCII text), identical texts score 1, similar text scores clearly higher than unrelated text, JSON shape, score scaling and 0.5 grid for odd maxima, evidence is always a substring of the answer (CRLF, odd spacing, Unicode, very long sentences), each trigger marker, marker precedence, and that failure messages and `toString()` do not echo the answer.
- `OpenAiClientsTest` uses `MockRestServiceServer` for the request shape (URL, key header, model, temperature, JSON format, `dimensions`, no `EvaluationContext` in the body), the success paths, every status in the mapping table and the wrong-embedding-length cases. The error bodies in these tests contain the API key and the answer text on purpose, and each test asserts that neither appears in any exception message or cause. Two more tests use a real local socket (no external network) to prove the read timeout and connection refusal work through the real HTTP stack.
- `LlmWiringTest` uses `ApplicationContextRunner` to check which beans exist per profile (mocks only under `mock`; real clients under default, `test` and others), the startup check, and that the `EMBEDDING_DIMENSION` default in `application.yml` equals the `vector(N)` size parsed from the V1 migration.

## 10. Planned design (not built)

Summarised from `PLAN.md` so decisions are visible in one place. Each is documented in detail here when it is built.

- Asynchronous evaluation through the Redis Stream `eval.jobs` (group `eval-workers`), retries with exponential backoff, at most 3 attempts, then `eval.dlq`.
- The LLM alone sets the score (the sum of criterion scores). Semantic similarity and keyword coverage only validate it, through `gap` and `confidence`.
- Low confidence, a large gap or a suspected prompt injection sends a result to teacher review. Overrides never overwrite `ai_score`.
