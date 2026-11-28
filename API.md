# RubricAI REST API Reference

Generated from the active Spring controllers (`AuthController`, `ExamController`, `QuestionController`, `RubricController`, `SubmissionController`, `ReviewController`, and Spring Boot Actuator).

## Conventions
- **Base URL:** `/api` (except `/actuator/health`)
- **Auth:** `Authorization: Bearer <JWT>`
- **Pagination:** Query params `page` (0-based), `size` (default 20, max 100); returns `{content, page, size, totalElements, totalPages}`.
- **Error body (`ApiError`):** `{timestamp, status, code, message, path, traceId, fieldErrors:[{field, message}]}`
- **Common error codes:** `400` validation/malformed request, `401` missing/invalid/expired token, `403` wrong role, `404` missing or non-owned resource, `409` conflict/optimistic lock/locked rubric, `422` incomplete rubric, `429` rate limit exceeded (with `Retry-After`).

---

## Auth (`AuthController`)

### `POST /api/auth/register`
- **Role:** Public
- **Request:** `{email: string (valid email, max 254, no leading/trailing spaces), password: string (8..72 UTF-8 bytes), role: "TEACHER" | "STUDENT"}`
- **Response (`201 Created`):** `{id: uuid, email: string, role: "TEACHER"|"STUDENT", createdAt: instant}`
- **Errors:** `400`, `409` (duplicate email)

### `POST /api/auth/login`
- **Role:** Public (rate limited: 5/min per IP + email)
- **Request:** `{email: string, password: string}`
- **Response (`200 OK`):** `{accessToken: string, tokenType: "Bearer", expiresAt: instant, role: "TEACHER"|"STUDENT"}`
- **Errors:** `400`, `401` (unknown email or wrong password), `429`

### `GET /api/auth/me`
- **Role:** Authenticated (`TEACHER` or `STUDENT`)
- **Response (`200 OK`):** `{id: uuid, email: string, role: "TEACHER"|"STUDENT"}`
- **Errors:** `401`, `404`

---

## Exams (`ExamController`)

### `GET /api/exams`
- **Role:** `TEACHER` (own exams) or `STUDENT` (all exams)
- **Response (`200 OK`):** `PageResponse` of:
  - Teacher: `{id: uuid, title: string, submissionCount: number, createdAt: instant, updatedAt: instant}`
  - Student: `{id: uuid, title: string}`
- **Errors:** `401`, `403`

### `POST /api/exams`
- **Role:** `TEACHER`
- **Request:** `{title: string (not blank, max 200)}`
- **Response (`201 Created`, `Location: /api/exams/{id}`):** `{id, title, submissionCount, createdAt, updatedAt}`
- **Errors:** `400`, `401`, `403`

### `GET /api/exams/{id}`
- **Role:** `TEACHER` (owner only) or `STUDENT`
- **Response (`200 OK`):** Teacher `{id, title, submissionCount, createdAt, updatedAt}` | Student `{id, title}`
- **Errors:** `401`, `403`, `404`

### `PUT /api/exams/{id}`
- **Role:** `TEACHER` (owner only)
- **Request:** `{title: string (not blank, max 200)}`
- **Response (`200 OK`):** `{id, title, submissionCount, createdAt, updatedAt}`
- **Errors:** `400`, `401`, `403`, `404`

### `DELETE /api/exams/{id}`
- **Role:** `TEACHER` (owner only)
- **Response (`204 No Content`):** empty
- **Errors:** `401`, `403`, `404`, `409` (exam has submissions)

---

## Questions (`QuestionController`)

### `GET /api/exams/{examId}/questions`
- **Role:** `TEACHER` (owner only) or `STUDENT`
- **Response (`200 OK`):** `PageResponse` of:
  - Teacher: `{id, examId, text, modelAnswer, keywords: string[], maxMarks, rubricMarksTotal, rubricComplete: boolean, position, createdAt, updatedAt}`
  - Student: `{id, text, maxMarks}`
- **Errors:** `401`, `403`, `404`

### `POST /api/exams/{examId}/questions`
- **Role:** `TEACHER` (owner only)
- **Request:** `{text: string (max 5000), modelAnswer: string (max 10000), keywords?: string[] (max 30 distinct, max 100 chars each), maxMarks: number (>0, <=1000, 0.5 step)}`
- **Response (`201 Created`, `Location: /api/questions/{id}`):** Teacher `QuestionResponse`
- **Errors:** `400`, `401`, `403`, `404`

### `GET /api/questions/{id}`
- **Role:** `TEACHER` (owner only) or `STUDENT`
- **Response (`200 OK`):** Teacher `QuestionResponse` | Student `{id, text, maxMarks}`
- **Errors:** `401`, `403`, `404`

### `PUT /api/questions/{id}`
- **Role:** `TEACHER` (owner only)
- **Request:** `{text, modelAnswer, keywords?, maxMarks}`
- **Response (`200 OK`):** Teacher `QuestionResponse`
- **Errors:** `400`, `401`, `403`, `404`, `409` (submissions exist and text or marks changed; modelAnswer/keywords changes remain allowed)

### `DELETE /api/questions/{id}`
- **Role:** `TEACHER` (owner only)
- **Response (`204 No Content`):** empty
- **Errors:** `401`, `403`, `404`, `409` (question has submissions)

---

## Rubric Criteria (`RubricController`)

### `GET /api/questions/{questionId}/criteria`
- **Role:** `TEACHER` (owner only)
- **Response (`200 OK`):** `PageResponse` of `{id, questionId, description, maxMarks, position, createdAt, updatedAt}`
- **Errors:** `401`, `403`, `404`

### `POST /api/questions/{questionId}/criteria`
- **Role:** `TEACHER` (owner only)
- **Request:** `{description: string (not blank, max 1000), maxMarks: number (>0, <= question maxMarks, 0.5 step)}`
- **Response (`201 Created`, `Location: /api/questions/{questionId}/criteria/{id}`):** `CriterionResponse`
- **Errors:** `400`, `401`, `403`, `404`, `409` (question has submissions)

### `PUT /api/questions/{questionId}/criteria/{criterionId}`
- **Role:** `TEACHER` (owner only)
- **Request:** `{description, maxMarks}`
- **Response (`200 OK`):** `CriterionResponse`
- **Errors:** `400`, `401`, `403`, `404`, `409` (question has submissions)

### `DELETE /api/questions/{questionId}/criteria/{criterionId}`
- **Role:** `TEACHER` (owner only)
- **Response (`204 No Content`):** empty
- **Errors:** `401`, `403`, `404`, `409` (question has submissions)

---

## Submissions (`SubmissionController`)

### `POST /api/submissions`
- **Role:** `STUDENT` (rate limited: 10/min per student)
- **Headers:** `Idempotency-Key` (required, 1–100 printable ASCII characters)
- **Request:** `{questionId: uuid, answerText: string (not blank, max 10000)}`
- **Response (`202 Accepted`, `Location: /api/submissions/{id}`):** `{id: uuid, status: "PENDING" | "PROCESSING" | "DONE" | "FAILED"}`
- **Errors:** `400`, `401`, `403`, `404` (question missing), `409` (same `Idempotency-Key` with different body), `422` (incomplete rubric), `429`

### `GET /api/submissions`
- **Role:** `STUDENT` (own submissions, newest first)
- **Response (`200 OK`):** `PageResponse` of `{id, questionId, answerText, status, createdAt, updatedAt, evaluation}` (`evaluation` is `null` if not yet evaluated; `{status: "NEEDS_REVIEW", totalFinalScore: null, maxMarks: null, criteria: null}` while pending teacher review; `{status: "AUTO_APPROVED"|"REVIEWED", totalFinalScore, maxMarks, criteria: [{criterionId, description, maxMarks, finalScore, justification, evidence}]}` once approved/reviewed)
- **Errors:** `401`, `403`

### `GET /api/submissions/{id}`
- **Role:** `STUDENT` (owner only)
- **Response (`200 OK`):** `SubmissionResponse` (same shape as list item)
- **Errors:** `401`, `403`, `404` (missing or another student's submission)

---

## Teacher Review & Override (`ReviewController`)

### `GET /api/reviews`
- **Role:** `TEACHER` (own exams only, `NEEDS_REVIEW` only, ordered by `confidence ASC`, then `createdAt ASC`)
- **Query Params:** `examId` (optional `uuid`), `page`, `size`
- **Response (`200 OK`):** `PageResponse` of `{evaluationId, submissionId, examId, examTitle, questionId, questionText, studentEmail, totalAiScore, totalFinalScore, maxMarks, confidence, gap, injectionFlag, reasons: ("LOW_CONFIDENCE"|"LARGE_GAP"|"INJECTION_SUSPECTED")[], createdAt}`
- **Errors:** `401`, `403`, `404` (if `examId` does not exist or belongs to another teacher)

### `GET /api/evaluations/{id}`
- **Role:** `TEACHER` (owner of exam only)
- **Response (`200 OK`):** `{id, submissionId, examId, examTitle, questionId, questionText, modelAnswer, studentEmail, answerText, status, injectionFlag, version, totalAiScore, totalFinalScore, maxMarks, signals: {semanticSim, keywordCov, llmRatio, expectedRatio, gap, llmSelfConfidence, confidence, confidenceThreshold, gapThreshold}, reasons, criteria: [{criterionId, description, maxMarks, aiScore, finalScore, justification, evidence}], auditHistory: [{id, criterionId, teacherId, action, oldFinalScore, newFinalScore, reason, createdAt}], reviewedBy, reviewedAt, reviewComment, createdAt, updatedAt}`
- **Errors:** `401`, `403`, `404`

### `PUT /api/evaluations/{id}/override`
- **Role:** `TEACHER` (owner of exam only)
- **Request:** `{version: number, comment?: string (max 1000), criteria?: [{criterionId: uuid, finalScore: number (>=0, <=criterion maxMarks, 0.5 step), reason?: string (max 500)}]}`
  - Empty/omitted `criteria` confirms as-is (`CONFIRM`, idempotent when already `REVIEWED`).
  - Non-empty `criteria` overrides specified criteria (`OVERRIDE`), recomputes `totalFinalScore` server-side, never modifies `aiScore`/`totalAiScore`, sets status `REVIEWED`, and writes `evaluation_audit` rows.
- **Response (`200 OK`):** `EvaluationDetailResponse`
- **Errors:** `400`, `401`, `403`, `404`, `409` (`OPTIMISTIC_LOCK` on stale `version`)

---

## Operations

### `GET /actuator/health`
- **Role:** Public
- **Response (`200 OK`):** `{status: "UP"}`
