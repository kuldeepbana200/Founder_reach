ALTER TABLE user_resume
    ADD COLUMN review_status VARCHAR(24) NOT NULL DEFAULT 'NOT_REVIEWED',
    ADD COLUMN approved_json JSONB,
    ADD COLUMN approved_at TIMESTAMPTZ;

ALTER TABLE user_resume
    ADD CONSTRAINT ck_user_resume_review_status CHECK (
        review_status IN ('NOT_REVIEWED', 'REVIEW_REQUIRED', 'APPROVED')
    );
