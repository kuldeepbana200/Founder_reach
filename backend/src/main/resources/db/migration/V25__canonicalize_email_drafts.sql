ALTER TABLE email_draft
    ADD COLUMN IF NOT EXISTS reviewed_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS legacy_campaign_draft_id UUID,
    ADD COLUMN IF NOT EXISTS legacy_campaign_id UUID,
    ADD COLUMN IF NOT EXISTS legacy_campaign_name VARCHAR(240),
    ADD COLUMN IF NOT EXISTS legacy_campaign_status VARCHAR(32),
    ADD COLUMN IF NOT EXISTS legacy_campaign_snapshot JSONB;

CREATE UNIQUE INDEX IF NOT EXISTS uq_email_draft_legacy_campaign_draft
    ON email_draft(legacy_campaign_draft_id)
    WHERE legacy_campaign_draft_id IS NOT NULL;

CREATE TABLE IF NOT EXISTS email_send_attempt (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    email_draft_id UUID NOT NULL REFERENCES email_draft(id) ON DELETE CASCADE,
    candidate_profile_id UUID NOT NULL REFERENCES candidate_profile(id) ON DELETE CASCADE,
    founder_id UUID NOT NULL REFERENCES founder(id) ON DELETE CASCADE,
    user_id UUID NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    recipient_email VARCHAR(320) NOT NULL,
    status VARCHAR(32) NOT NULL,
    failure_code VARCHAR(80),
    started_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    completed_at TIMESTAMPTZ,
    CONSTRAINT ck_email_send_attempt_status
        CHECK (status IN ('SENDING', 'SMTP_ACCEPTED', 'FAILED', 'UNKNOWN'))
);

CREATE INDEX IF NOT EXISTS idx_email_send_attempt_draft_started
    ON email_send_attempt(email_draft_id, started_at DESC, id DESC);

CREATE UNIQUE INDEX IF NOT EXISTS uq_email_send_attempt_active_founder
    ON email_send_attempt(candidate_profile_id, founder_id)
    WHERE status = 'SENDING';

DO $$
BEGIN
    IF EXISTS (
        SELECT 1
        FROM campaign_draft cd
        JOIN outreach_campaign oc ON oc.id = cd.campaign_id
        LEFT JOIN LATERAL (
            SELECT cp.id
            FROM candidate_profile cp
            WHERE cp.user_id = oc.user_id
            ORDER BY cp.created_at DESC
            LIMIT 1
        ) profile ON TRUE
        WHERE profile.id IS NULL
    ) THEN
        RAISE EXCEPTION
            'Cannot import every campaign draft: at least one campaign owner has no candidate profile.';
    END IF;
END $$;

INSERT INTO email_draft (
    candidate_profile_id,
    founder_id,
    subject,
    body,
    factual_basis,
    created_at,
    updated_at,
    reviewed_at,
    legacy_campaign_draft_id,
    legacy_campaign_id,
    legacy_campaign_name,
    legacy_campaign_status,
    legacy_campaign_snapshot
)
SELECT profile.id,
       cd.founder_id,
       COALESCE(cd.subject, ''),
       COALESCE(cd.body, ''),
       CASE
           WHEN jsonb_typeof(cd.personalization_context) = 'array'
               THEN cd.personalization_context
           ELSE '[]'::jsonb
       END,
       cd.created_at,
       cd.updated_at,
       CASE WHEN upper(cd.status) = 'APPROVED' THEN cd.updated_at ELSE NULL END,
       cd.id,
       cd.campaign_id,
       oc.name,
       cd.status,
       jsonb_build_object('campaign', to_jsonb(oc), 'draft', to_jsonb(cd))
FROM campaign_draft cd
JOIN outreach_campaign oc ON oc.id = cd.campaign_id
JOIN LATERAL (
    SELECT cp.id
    FROM candidate_profile cp
    WHERE cp.user_id = oc.user_id
    ORDER BY cp.created_at DESC
    LIMIT 1
) profile ON TRUE
ON CONFLICT (legacy_campaign_draft_id)
    WHERE legacy_campaign_draft_id IS NOT NULL
    DO NOTHING;

ALTER TABLE outreach_activity
    DROP CONSTRAINT IF EXISTS ck_outreach_activity_type;

ALTER TABLE outreach_activity
    ADD CONSTRAINT ck_outreach_activity_type CHECK (
        activity_type IN (
            'DRAFT_PREPARED', 'DRAFT_EDITED', 'EMAIL_REVIEWED',
            'TEST_EMAIL_SENT_TO_SELF', 'FOUNDER_EMAIL_SENT', 'CONTACTED_MANUALLY',
            'RESPONSE_RECEIVED', 'FOLLOW_UP_SCHEDULED',
            'MEETING_SCHEDULED', 'NOTE_ADDED', 'STATUS_CHANGED',
            'LEGACY_STATE_SNAPSHOT', 'OUTREACH_TRACKING_STARTED'
        )
    );
