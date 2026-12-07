ALTER TABLE outreach_activity
    ADD COLUMN IF NOT EXISTS next_action TEXT,
    ADD COLUMN IF NOT EXISTS completed_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS cancelled_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS status_before VARCHAR(32),
    ADD COLUMN IF NOT EXISTS status_after VARCHAR(32);

UPDATE outreach_activity activity
SET next_action = outreach.next_action,
    scheduled_for = COALESCE(activity.scheduled_for, outreach.follow_up_at)
FROM outreach
WHERE outreach.id = activity.outreach_id
  AND outreach.follow_up_at IS NOT NULL
  AND activity.id = (
      SELECT latest.id
      FROM outreach_activity latest
      WHERE latest.outreach_id = outreach.id
        AND latest.activity_type IN ('FOLLOW_UP_SCHEDULED', 'MEETING_SCHEDULED')
      ORDER BY latest.recorded_at DESC, latest.id DESC
      LIMIT 1
  )
  AND activity.next_action IS NULL;
