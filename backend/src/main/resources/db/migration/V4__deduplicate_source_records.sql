DELETE FROM source_record older
USING source_record newer
WHERE older.startup_id IS NOT NULL
  AND older.startup_id = newer.startup_id
  AND older.field_name = newer.field_name
  AND older.source_url = newer.source_url
  AND older.id < newer.id;

DELETE FROM source_record older
USING source_record newer
WHERE older.founder_id IS NOT NULL
  AND older.founder_id = newer.founder_id
  AND older.field_name = newer.field_name
  AND older.source_url = newer.source_url
  AND older.id < newer.id;

CREATE UNIQUE INDEX uq_source_record_startup_field_url
    ON source_record(startup_id, field_name, source_url)
    WHERE startup_id IS NOT NULL;

CREATE UNIQUE INDEX uq_source_record_founder_field_url
    ON source_record(founder_id, field_name, source_url)
    WHERE founder_id IS NOT NULL;

CREATE INDEX idx_email_draft_founder_updated ON email_draft(founder_id, updated_at DESC);
CREATE INDEX idx_match_profile_score ON match_result(candidate_profile_id, total_score DESC);
