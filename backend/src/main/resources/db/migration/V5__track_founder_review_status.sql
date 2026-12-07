ALTER TABLE founder
    ADD COLUMN record_status VARCHAR(32) NOT NULL DEFAULT 'CANDIDATE';

CREATE INDEX idx_founder_record_status ON founder(record_status);
