-- V2: submissions table, constraints, and indexes.
-- Primary keys are uuid (gen_random_uuid()).
-- Each submission is created by a student in response to a question with an idempotency key.

CREATE TABLE submissions (
    id              uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    question_id     uuid         NOT NULL REFERENCES questions (id) ON DELETE RESTRICT,
    student_id      uuid         NOT NULL REFERENCES users (id),
    answer_text     text         NOT NULL,
    idempotency_key varchar(100) NOT NULL,
    status          varchar(20)  NOT NULL DEFAULT 'PENDING',
    injection_flag  boolean      NOT NULL DEFAULT false,
    attempts        integer      NOT NULL DEFAULT 0,
    failure_reason  text,
    published_at    timestamptz,
    created_at      timestamptz  NOT NULL DEFAULT now(),
    updated_at      timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT ck_submissions_status CHECK (status IN ('PENDING', 'PROCESSING', 'DONE', 'FAILED')),
    CONSTRAINT ck_submissions_attempts CHECK (attempts >= 0),
    CONSTRAINT ck_submissions_answer_text_not_blank CHECK (length(trim(answer_text)) > 0),
    CONSTRAINT uk_submissions_student_idempotency UNIQUE (student_id, idempotency_key)
);

CREATE INDEX idx_submissions_student_id_created_at ON submissions (student_id, created_at DESC);
CREATE INDEX idx_submissions_question_id ON submissions (question_id);
CREATE INDEX idx_submissions_pending ON submissions (status) WHERE status IN ('PENDING', 'PROCESSING');
