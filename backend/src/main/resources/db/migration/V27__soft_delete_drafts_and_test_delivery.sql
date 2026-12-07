ALTER TABLE email_draft
    ADD COLUMN IF NOT EXISTS deleted_at TIMESTAMPTZ;

CREATE INDEX IF NOT EXISTS idx_email_draft_active
    ON email_draft(candidate_profile_id, deleted_at);

ALTER TABLE email_send_attempt
    ADD COLUMN IF NOT EXISTS intended_recipient_email VARCHAR(320),
    ADD COLUMN IF NOT EXISTS delivery_type VARCHAR(32);

UPDATE email_send_attempt
SET delivery_type = 'LEGACY'
WHERE delivery_type IS NULL;

ALTER TABLE outreach_activity
    DROP CONSTRAINT IF EXISTS ck_outreach_activity_type;

ALTER TABLE outreach_activity
    ADD CONSTRAINT ck_outreach_activity_type CHECK (
        activity_type IN (
            'DRAFT_PREPARED', 'DRAFT_EDITED', 'EMAIL_REVIEWED',
            'TEST_EMAIL_SENT_TO_SELF', 'FOUNDER_EMAIL_SENT',
            'TEST_REDIRECTED_DELIVERY', 'CONTACTED_MANUALLY',
            'RESPONSE_RECEIVED', 'FOLLOW_UP_SCHEDULED',
            'MEETING_SCHEDULED', 'NOTE_ADDED', 'STATUS_CHANGED',
            'LEGACY_STATE_SNAPSHOT', 'OUTREACH_TRACKING_STARTED'
        )
    );
