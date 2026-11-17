-- V1: pgvector extension, users, exams, questions, rubric_criteria.
-- Later migrations: V2 submissions, V3 evaluations/criterion_scores/evaluation_audit, V4 indexes.
-- Primary keys are uuid (gen_random_uuid() is built in since PostgreSQL 13).

CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE users (
    id            uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    email         varchar(254) NOT NULL,
    password_hash varchar(100) NOT NULL,
    role          varchar(20)  NOT NULL,
    created_at    timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT ck_users_role CHECK (role IN ('TEACHER', 'STUDENT'))
);

-- Unique on the lower-cased email so "A@x.com" and "a@x.com" cannot both register.
CREATE UNIQUE INDEX ux_users_email_lower ON users (lower(email));

CREATE TABLE exams (
    id         uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    teacher_id uuid         NOT NULL REFERENCES users (id),
    title      varchar(255) NOT NULL,
    created_at timestamptz  NOT NULL DEFAULT now(),
    updated_at timestamptz  NOT NULL DEFAULT now()
);

CREATE INDEX idx_exams_teacher_id ON exams (teacher_id);

CREATE TABLE questions (
    id              uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    exam_id         uuid          NOT NULL REFERENCES exams (id) ON DELETE CASCADE,
    text            text          NOT NULL,
    model_answer    text          NOT NULL,
    keywords        text[]        NOT NULL DEFAULT '{}',
    max_marks       numeric(5, 1) NOT NULL,
    -- Dimension 1536 is fixed here. EMBEDDING_MODEL and the mock embedding client must produce
    -- exactly this size. Changing models later needs a new migration and re-embedding.
    model_embedding vector(1536),
    position        integer       NOT NULL DEFAULT 0,
    created_at      timestamptz   NOT NULL DEFAULT now(),
    updated_at      timestamptz   NOT NULL DEFAULT now(),
    CONSTRAINT ck_questions_max_marks CHECK (max_marks > 0)
);

CREATE INDEX idx_questions_exam_id ON questions (exam_id);

-- sum(rubric_criteria.max_marks) == questions.max_marks cannot be a row constraint while criteria
-- are added one at a time. It is enforced in the exam service layer (ST-3) and re-checked at
-- submission time (ST-4).
CREATE TABLE rubric_criteria (
    id          uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    question_id uuid          NOT NULL REFERENCES questions (id) ON DELETE CASCADE,
    description text          NOT NULL,
    max_marks   numeric(5, 1) NOT NULL,
    position    integer       NOT NULL DEFAULT 0,
    created_at  timestamptz   NOT NULL DEFAULT now(),
    updated_at  timestamptz   NOT NULL DEFAULT now(),
    CONSTRAINT ck_rubric_criteria_max_marks CHECK (max_marks > 0)
);

CREATE INDEX idx_rubric_criteria_question_id ON rubric_criteria (question_id);
