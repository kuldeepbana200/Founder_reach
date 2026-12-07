package com.proofr.founderreach.workspace;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public record DatabaseCandidate(
        UUID startupId,
        UUID founderId,
        String companyName,
        String websiteUrl,
        String companyDomain,
        String industry,
        String location,
        String companyDescription,
        String recordStatus,
        String companyStatus,
        String founderName,
        String identityStatus,
        String sourceReviewStatus,
        boolean curatedSeed,
        String founderRole,
        String founderDescription,
        String founderProfileUrl,
        String founderEmail,
        String emailSource,
        String emailStatus,
        String contactResearchStatus,
        OffsetDateTime emailVerifiedAt,
        OffsetDateTime lastVerifiedAt,
        OffsetDateTime savedAt,
        String companyEntityId,
        String founderEntityId,
        List<SourceRecord> sources,
        List<ContactRecord> contacts,
        List<FounderProfileFact> founderProfileFacts,
        List<CompanyEvidence> companyEvidence,
        boolean savedByCurrentUser) {

    public record SourceRecord(UUID id, String fieldName, String sourceUrl, String sourceKind,
                               String evidenceNote, OffsetDateTime observedAt) {}

    public record FounderProfileFact(UUID sourceRecordId, String fieldName, String factType,
                                     String value, String sourceUrl, String sourceType,
                                     OffsetDateTime observedAt, String verificationStatus,
                                     String evidenceOrigin) {
        public boolean eligibleForMatching() {
            return FounderEvidenceNoteParser.isEligibleVerificationStatus(verificationStatus);
        }
    }

    public record CompanyEvidence(UUID sourceRecordId, String fieldName, String sourceUrl,
                                  String sourceType, String evidenceNote,
                                  OffsetDateTime observedAt) {
        private FounderEvidenceNoteParser.Parsed parsedEvidence() {
            return FounderEvidenceNoteParser.parse(evidenceNote, sourceType);
        }

        @Override
        public String sourceType() {
            return parsedEvidence().sourceType();
        }

        public String factType() {
            return parsedEvidence().factType();
        }

        public String value() {
            return parsedEvidence().value();
        }

        public String verificationStatus() {
            return parsedEvidence().verificationStatus();
        }

        public boolean eligibleForMatching() {
            return FounderEvidenceNoteParser.isEligibleVerificationStatus(verificationStatus());
        }
    }
}
