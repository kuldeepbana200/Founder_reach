ALTER TABLE outreach_activity
    ADD COLUMN scheduled_for TIMESTAMPTZ;

ALTER TABLE meeting
    ADD COLUMN activity_id UUID REFERENCES outreach_activity(id) ON DELETE CASCADE;

CREATE UNIQUE INDEX uq_meeting_activity_id
    ON meeting(activity_id)
    WHERE activity_id IS NOT NULL;

ALTER TABLE outreach_activity
    DROP CONSTRAINT ck_outreach_activity_type;

ALTER TABLE outreach_activity
    ADD CONSTRAINT ck_outreach_activity_type CHECK (
        activity_type IN (
            'DRAFT_PREPARED', 'DRAFT_EDITED', 'EMAIL_REVIEWED',
            'TEST_EMAIL_SENT_TO_SELF', 'CONTACTED_MANUALLY',
            'RESPONSE_RECEIVED', 'FOLLOW_UP_SCHEDULED',
            'MEETING_SCHEDULED', 'NOTE_ADDED', 'STATUS_CHANGED',
            'LEGACY_STATE_SNAPSHOT', 'OUTREACH_TRACKING_STARTED'
        )
    );
