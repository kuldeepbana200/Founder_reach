ALTER TABLE candidate_profile
    ADD COLUMN institution_name VARCHAR(240),
    ADD COLUMN degree VARCHAR(120),
    ADD COLUMN field_of_study VARCHAR(160),
    ADD COLUMN graduation_year INTEGER,
    ADD COLUMN legacy_experience TEXT,
    ADD COLUMN legacy_education TEXT;

UPDATE candidate_profile
SET legacy_education = education
WHERE education IS NOT NULL AND btrim(education) <> '';

UPDATE candidate_profile
SET legacy_experience = experience
WHERE experience IS NOT NULL AND btrim(experience) <> '';
