CREATE TABLE app_user (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    full_name VARCHAR(160) NOT NULL,
    email VARCHAR(320) NOT NULL,
    normalized_email VARCHAR(320) NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_app_user_normalized_email UNIQUE (normalized_email)
);

CREATE TABLE password_reset_token (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    token_hash VARCHAR(64) NOT NULL UNIQUE,
    expires_at TIMESTAMPTZ NOT NULL,
    used_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_password_reset_token_user ON password_reset_token(user_id);

ALTER TABLE candidate_profile
    ADD COLUMN user_id UUID REFERENCES app_user(id) ON DELETE CASCADE;

CREATE INDEX idx_candidate_profile_user ON candidate_profile(user_id);

ALTER TABLE startup
    ADD COLUMN owner_user_id UUID REFERENCES app_user(id) ON DELETE CASCADE;

CREATE INDEX idx_startup_owner ON startup(owner_user_id);

ALTER TABLE email_draft
    ADD COLUMN test_recipient VARCHAR(320),
    ADD COLUMN test_sent_at TIMESTAMPTZ;
