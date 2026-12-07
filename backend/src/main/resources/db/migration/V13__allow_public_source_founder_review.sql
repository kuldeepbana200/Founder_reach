ALTER TABLE founder
    DROP CONSTRAINT ck_founder_identity_status;

ALTER TABLE founder
    ADD CONSTRAINT ck_founder_identity_status CHECK (
        identity_status IN (
            'MANUAL_UNREVIEWED', 'HUMAN_CONFIRMED', 'NEEDS_REVIEW',
            'UNRESOLVED', 'NON_PERSON', 'PUBLIC_SOURCE_UNVERIFIED'
        )
    );
