ALTER TABLE founder ADD COLUMN wikidata_entity_id VARCHAR(32);
CREATE UNIQUE INDEX uq_founder_wikidata_entity ON founder(wikidata_entity_id) WHERE wikidata_entity_id IS NOT NULL;
