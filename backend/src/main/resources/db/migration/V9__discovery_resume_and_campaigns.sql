CREATE EXTENSION IF NOT EXISTS pg_trgm;

ALTER TABLE startup
    ADD COLUMN IF NOT EXISTS normalized_name VARCHAR(240),
    ADD COLUMN IF NOT EXISTS stage VARCHAR(100);

UPDATE startup
SET normalized_name = lower(regexp_replace(trim(name), '[^a-zA-Z0-9]+', ' ', 'g'))
WHERE normalized_name IS NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uq_startup_normalized_owner
    ON startup(normalized_name, owner_user_id);

CREATE TABLE IF NOT EXISTS company_alias (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    startup_id UUID NOT NULL REFERENCES startup(id) ON DELETE CASCADE,
    alias VARCHAR(240) NOT NULL,
    normalized_alias VARCHAR(240) NOT NULL,
    source_url TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_company_alias UNIQUE (startup_id, normalized_alias)
);

CREATE INDEX IF NOT EXISTS idx_company_alias_normalized ON company_alias(normalized_alias);

CREATE TABLE IF NOT EXISTS user_resume (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    original_filename VARCHAR(255) NOT NULL,
    stored_filename VARCHAR(255) NOT NULL,
    mime_type VARCHAR(160) NOT NULL,
    file_size BIGINT NOT NULL,
    extracted_text TEXT,
    extracted_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    parse_status VARCHAR(32) NOT NULL DEFAULT 'UPLOADED',
    parse_message TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_user_resume_user ON user_resume(user_id, created_at DESC);

CREATE TABLE IF NOT EXISTS outreach_campaign (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    name VARCHAR(240) NOT NULL,
    template_subject TEXT,
    template_body TEXT,
    status VARCHAR(32) NOT NULL DEFAULT 'DRAFT',
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_outreach_campaign_user ON outreach_campaign(user_id, updated_at DESC);

CREATE TABLE IF NOT EXISTS campaign_draft (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    campaign_id UUID NOT NULL REFERENCES outreach_campaign(id) ON DELETE CASCADE,
    founder_id UUID NOT NULL REFERENCES founder(id) ON DELETE CASCADE,
    recipient_email VARCHAR(320),
    subject TEXT,
    body TEXT,
    personalization_context JSONB NOT NULL DEFAULT '{}'::jsonb,
    status VARCHAR(32) NOT NULL DEFAULT 'DRAFT',
    attach_resume BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_campaign_founder UNIQUE (campaign_id, founder_id)
);

CREATE INDEX IF NOT EXISTS idx_campaign_draft_campaign ON campaign_draft(campaign_id, status);
