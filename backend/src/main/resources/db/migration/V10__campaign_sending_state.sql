ALTER TABLE email_draft
    ADD COLUMN IF NOT EXISTS test_send_status VARCHAR(32),
    ADD COLUMN IF NOT EXISTS test_send_attempt_id UUID;

ALTER TABLE outreach_campaign
    ADD COLUMN IF NOT EXISTS sending_interval_ms INTEGER NOT NULL DEFAULT 1500,
    ADD COLUMN IF NOT EXISTS live_send_enabled BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE campaign_draft
    ADD COLUMN IF NOT EXISTS submission_key UUID,
    ADD COLUMN IF NOT EXISTS send_attempt_id UUID,
    ADD COLUMN IF NOT EXISTS send_started_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS sent_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS last_error TEXT,
    ADD COLUMN IF NOT EXISTS test_mode BOOLEAN NOT NULL DEFAULT TRUE;

CREATE UNIQUE INDEX IF NOT EXISTS uq_campaign_draft_submission
    ON campaign_draft(submission_key)
    WHERE submission_key IS NOT NULL;
