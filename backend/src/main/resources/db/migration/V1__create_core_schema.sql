CREATE EXTENSION IF NOT EXISTS pgcrypto;

CREATE TABLE candidate_profile (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    display_name VARCHAR(160) NOT NULL,
    education TEXT,
    experience TEXT,
    skills TEXT,
    interests TEXT,
    preferred_roles TEXT,
    preferred_locations TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE startup (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name VARCHAR(240) NOT NULL,
    website_url TEXT,
    industry VARCHAR(160),
    location VARCHAR(160),
    stage VARCHAR(100),
    description TEXT,
    wikidata_entity_id VARCHAR(32),
    record_status VARCHAR(32) NOT NULL DEFAULT 'CANDIDATE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_startup_wikidata_entity UNIQUE (wikidata_entity_id)
);

CREATE TABLE founder (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    startup_id UUID NOT NULL REFERENCES startup(id) ON DELETE CASCADE,
    full_name VARCHAR(200) NOT NULL,
    role VARCHAR(160),
    public_profile_url TEXT,
    email VARCHAR(320),
    email_status VARCHAR(32) NOT NULL DEFAULT 'NOT_FOUND',
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_founder_startup_name UNIQUE (startup_id, full_name)
);

CREATE TABLE source_record (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    startup_id UUID REFERENCES startup(id) ON DELETE CASCADE,
    founder_id UUID REFERENCES founder(id) ON DELETE CASCADE,
    field_name VARCHAR(100) NOT NULL,
    source_url TEXT NOT NULL,
    source_kind VARCHAR(40) NOT NULL,
    evidence_note TEXT,
    observed_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_source_record_owner CHECK (startup_id IS NOT NULL OR founder_id IS NOT NULL)
);

CREATE TABLE match_result (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    candidate_profile_id UUID NOT NULL REFERENCES candidate_profile(id) ON DELETE CASCADE,
    founder_id UUID NOT NULL REFERENCES founder(id) ON DELETE CASCADE,
    total_score NUMERIC(5,2) NOT NULL,
    explanation JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_match_profile_founder UNIQUE (candidate_profile_id, founder_id)
);

CREATE TABLE email_draft (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    candidate_profile_id UUID NOT NULL REFERENCES candidate_profile(id) ON DELETE CASCADE,
    founder_id UUID NOT NULL REFERENCES founder(id) ON DELETE CASCADE,
    subject TEXT NOT NULL,
    body TEXT NOT NULL,
    factual_basis JSONB NOT NULL DEFAULT '[]'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE outreach (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    candidate_profile_id UUID NOT NULL REFERENCES candidate_profile(id) ON DELETE CASCADE,
    founder_id UUID NOT NULL REFERENCES founder(id) ON DELETE CASCADE,
    status VARCHAR(32) NOT NULL DEFAULT 'SAVED',
    last_action_at TIMESTAMPTZ,
    follow_up_at TIMESTAMPTZ,
    notes TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_outreach_profile_founder UNIQUE (candidate_profile_id, founder_id)
);

CREATE TABLE meeting (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    outreach_id UUID NOT NULL REFERENCES outreach(id) ON DELETE CASCADE,
    scheduled_at TIMESTAMPTZ,
    notes TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_startup_industry ON startup(industry);
CREATE INDEX idx_founder_startup ON founder(startup_id);
CREATE INDEX idx_outreach_status_followup ON outreach(status, follow_up_at);
