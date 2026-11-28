-- V3: evaluations, criterion_scores, and evaluation_audit tables.

CREATE TABLE evaluations (
    id                  uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    submission_id       uuid          NOT NULL REFERENCES submissions (id),
    total_ai_score      numeric(5, 1) NOT NULL,
    total_final_score   numeric(5, 1) NOT NULL,
    confidence          numeric(4, 3) NOT NULL,
    status              varchar(20)   NOT NULL,
    llm_ratio           numeric(5, 4) NOT NULL,
    semantic_sim        numeric(5, 4) NOT NULL,
    keyword_cov         numeric(5, 4),
    llm_self_confidence numeric(5, 4) NOT NULL,
    gap                 numeric(4, 3) NOT NULL,
    reviewed_by         uuid          REFERENCES users (id),
    reviewed_at         timestamptz,
    review_comment      text,
    version             bigint        NOT NULL DEFAULT 0,
    created_at          timestamptz   NOT NULL DEFAULT now(),
    updated_at          timestamptz   NOT NULL DEFAULT now(),
    CONSTRAINT uk_evaluations_submission UNIQUE (submission_id),
    CONSTRAINT ck_evaluations_confidence CHECK (confidence >= 0 AND confidence <= 1),
    CONSTRAINT ck_evaluations_status CHECK (status IN ('AUTO_APPROVED', 'NEEDS_REVIEW', 'REVIEWED')),
    CONSTRAINT ck_evaluations_total_ai_nonneg CHECK (total_ai_score >= 0),
    CONSTRAINT ck_evaluations_total_final_nonneg CHECK (total_final_score >= 0),
    CONSTRAINT ck_evaluations_gap CHECK (gap >= 0 AND gap <= 1)
);

CREATE INDEX idx_evaluations_needs_review
    ON evaluations (status, confidence, created_at)
    WHERE status = 'NEEDS_REVIEW';

CREATE TABLE criterion_scores (
    id            uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    evaluation_id uuid          NOT NULL REFERENCES evaluations (id) ON DELETE CASCADE,
    criterion_id  uuid          NOT NULL REFERENCES rubric_criteria (id),
    ai_score      numeric(5, 1) NOT NULL,
    final_score   numeric(5, 1) NOT NULL,
    justification text          NOT NULL,
    evidence      text,
    CONSTRAINT uk_criterion_scores_eval_criterion UNIQUE (evaluation_id, criterion_id),
    CONSTRAINT ck_criterion_scores_ai_nonneg CHECK (ai_score >= 0),
    CONSTRAINT ck_criterion_scores_final_nonneg CHECK (final_score >= 0),
    CONSTRAINT ck_criterion_scores_ai_half_step CHECK (mod(ai_score * 2, 1) = 0),
    CONSTRAINT ck_criterion_scores_final_half_step CHECK (mod(final_score * 2, 1) = 0)
);

CREATE TABLE evaluation_audit (
    id              uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    evaluation_id   uuid          NOT NULL REFERENCES evaluations (id),
    criterion_id    uuid          REFERENCES rubric_criteria (id),
    teacher_id      uuid          NOT NULL REFERENCES users (id),
    action          varchar(20)   NOT NULL,
    old_final_score numeric(5, 1) NOT NULL,
    new_final_score numeric(5, 1) NOT NULL,
    reason          text,
    created_at      timestamptz   NOT NULL DEFAULT now(),
    CONSTRAINT ck_evaluation_audit_action CHECK (action IN ('OVERRIDE', 'CONFIRM'))
);

CREATE INDEX idx_evaluation_audit_evaluation_id ON evaluation_audit (evaluation_id);
