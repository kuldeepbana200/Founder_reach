ALTER TABLE founder
    ADD COLUMN identity_status VARCHAR(32) NOT NULL DEFAULT 'MANUAL_UNREVIEWED',
    ADD COLUMN identity_source_label TEXT,
    ADD COLUMN contact_research_status VARCHAR(32) NOT NULL DEFAULT 'NOT_RESEARCHED';

ALTER TABLE founder
    ADD CONSTRAINT ck_founder_identity_status CHECK (
        identity_status IN ('MANUAL_UNREVIEWED', 'HUMAN_CONFIRMED', 'NEEDS_REVIEW', 'UNRESOLVED', 'NON_PERSON')
    ),
    ADD CONSTRAINT ck_founder_contact_research_status CHECK (
        contact_research_status IN ('NOT_RESEARCHED', 'RESEARCHING', 'NOT_FOUND', 'FOUND_UNVERIFIED', 'RESEARCH_FAILED')
    );

UPDATE founder
SET identity_source_label = full_name,
    identity_status = 'NEEDS_REVIEW',
    email_status = CASE
        WHEN upper(email_status) = 'BOUNCED' THEN 'BOUNCED'
        WHEN email IS NOT NULL AND btrim(email) <> '' THEN 'FOUND_UNVERIFIED'
        ELSE email_status
    END,
    email_verified_at = CASE WHEN upper(email_status) = 'BOUNCED' THEN email_verified_at ELSE NULL END,
    contact_research_status = CASE
        WHEN email IS NOT NULL AND btrim(email) <> '' THEN 'FOUND_UNVERIFIED'
        ELSE 'NOT_RESEARCHED'
    END
WHERE wikidata_entity_id IS NOT NULL;

UPDATE founder
SET email_status = CASE
        WHEN upper(email_status) = 'BOUNCED' THEN 'BOUNCED'
        ELSE 'FOUND_UNVERIFIED'
    END,
    email_verified_at = CASE WHEN upper(email_status) = 'BOUNCED' THEN email_verified_at ELSE NULL END,
    contact_research_status = 'FOUND_UNVERIFIED'
WHERE email IS NOT NULL AND btrim(email) <> '';

CREATE INDEX idx_founder_identity_status ON founder(identity_status);
CREATE INDEX idx_founder_contact_research_status ON founder(contact_research_status);

CREATE TABLE contact_record (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    founder_id UUID REFERENCES founder(id) ON DELETE CASCADE,
    startup_id UUID REFERENCES startup(id) ON DELETE CASCADE,
    email VARCHAR(320) NOT NULL,
    owner_type VARCHAR(16) NOT NULL,
    contact_type VARCHAR(40) NOT NULL,
    discovery_source VARCHAR(80) NOT NULL,
    source_url TEXT,
    source_title TEXT,
    discovered_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    verification_status VARCHAR(32) NOT NULL DEFAULT 'FOUND_UNVERIFIED',
    last_verified_at TIMESTAMPTZ,
    verification_method VARCHAR(80),
    evidence TEXT,
    confidence NUMERIC(3,2),
    CONSTRAINT ck_contact_record_owner CHECK (
        (owner_type = 'FOUNDER' AND founder_id IS NOT NULL AND startup_id IS NULL)
        OR (owner_type = 'COMPANY' AND startup_id IS NOT NULL AND founder_id IS NULL)
    ),
    CONSTRAINT ck_contact_record_confidence CHECK (confidence IS NULL OR (confidence >= 0 AND confidence <= 1)),
    CONSTRAINT ck_contact_record_verification_status CHECK (
        verification_status IN ('NOT_RESEARCHED', 'RESEARCHING', 'NOT_FOUND', 'FOUND_UNVERIFIED',
                                'DOMAIN_CHECKED', 'VERIFIED', 'BOUNCED', 'RESEARCH_FAILED')
    )
);

CREATE UNIQUE INDEX uq_contact_record_founder_email
    ON contact_record(founder_id, lower(email))
    WHERE founder_id IS NOT NULL;
CREATE UNIQUE INDEX uq_contact_record_company_email
    ON contact_record(startup_id, lower(email))
    WHERE startup_id IS NOT NULL;
CREATE INDEX idx_contact_record_founder ON contact_record(founder_id, discovered_at DESC);
CREATE INDEX idx_contact_record_company ON contact_record(startup_id, discovered_at DESC);

INSERT INTO contact_record(founder_id, email, owner_type, contact_type, discovery_source,
                           source_title, verification_status, verification_method, evidence)
SELECT id, lower(btrim(email)), 'FOUNDER', 'PROFESSIONAL', 'LEGACY_FOUNDER_RECORD',
       'Existing saved founder contact',
       CASE WHEN upper(email_status) = 'BOUNCED' THEN 'BOUNCED' ELSE 'FOUND_UNVERIFIED' END,
       'LEGACY_UNVERIFIED',
       'Migrated from the existing founder email field; mailbox ownership was not verified.'
FROM founder
WHERE email IS NOT NULL AND btrim(email) <> ''
ON CONFLICT DO NOTHING;

CREATE TABLE contact_research_batch (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE contact_research_job (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    founder_id UUID NOT NULL REFERENCES founder(id) ON DELETE CASCADE,
    status VARCHAR(32) NOT NULL DEFAULT 'QUEUED',
    progress_message TEXT,
    error_message TEXT,
    emails_discovered INTEGER NOT NULL DEFAULT 0,
    founder_email_found BOOLEAN NOT NULL DEFAULT FALSE,
    founder_emails_discovered INTEGER NOT NULL DEFAULT 0,
    company_emails_discovered INTEGER NOT NULL DEFAULT 0,
    domain_checked_count INTEGER NOT NULL DEFAULT 0,
    started_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_contact_research_job_status CHECK (
        status IN ('QUEUED', 'RESEARCHING', 'COMPLETED', 'NOT_FOUND', 'FAILED')
    )
);

CREATE INDEX idx_contact_research_job_user ON contact_research_job(user_id, created_at DESC);
CREATE INDEX idx_contact_research_job_founder ON contact_research_job(founder_id, created_at DESC);
CREATE UNIQUE INDEX uq_contact_research_job_active
    ON contact_research_job(user_id, founder_id)
    WHERE status IN ('QUEUED', 'RESEARCHING');

CREATE TABLE contact_research_batch_item (
    batch_id UUID NOT NULL REFERENCES contact_research_batch(id) ON DELETE CASCADE,
    job_id UUID NOT NULL REFERENCES contact_research_job(id) ON DELETE CASCADE,
    PRIMARY KEY (batch_id, job_id)
);
