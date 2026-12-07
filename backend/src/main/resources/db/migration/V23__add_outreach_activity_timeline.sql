ALTER TABLE outreach
    ADD COLUMN next_action TEXT;

CREATE TABLE outreach_activity (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    outreach_id UUID NOT NULL REFERENCES outreach(id) ON DELETE CASCADE,
    actor_user_id UUID NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    activity_type VARCHAR(40) NOT NULL,
    details TEXT,
    occurred_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_outreach_activity_type CHECK (
        activity_type IN (
            'DRAFT_PREPARED', 'DRAFT_EDITED', 'EMAIL_REVIEWED',
            'TEST_EMAIL_SENT_TO_SELF', 'CONTACTED_MANUALLY',
            'RESPONSE_RECEIVED', 'FOLLOW_UP_SCHEDULED',
            'MEETING_SCHEDULED', 'NOTE_ADDED', 'STATUS_CHANGED',
            'LEGACY_STATE_SNAPSHOT'
        )
    )
);

CREATE INDEX idx_outreach_activity_timeline
    ON outreach_activity(outreach_id, occurred_at, recorded_at, id);
