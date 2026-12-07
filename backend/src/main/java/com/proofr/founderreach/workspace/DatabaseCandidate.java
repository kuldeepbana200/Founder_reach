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
        public FounderProfileFact(UUID sourceRecordId, String fieldName, String factType,
                                  String value, String sourceUrl, String sourceType,
                                  OffsetDateTime observedAt) {
            this(sourceRecordId, fieldName, factType, value, sourceUrl, sourceType, observedAt, null, null);
        }

        public boolean isEligibleForAutomaticUse() {
            return EvidenceNoteParser.isAutomaticUseAllowed(verificationStatus);
        }
    }

    public record CompanyEvidence(UUID sourceRecordId, String fieldName, String sourceUrl,
                                  String sourceType, String evidenceNote,
                                  OffsetDateTime observedAt, String factType, String value,
                                  String verificationStatus, String evidenceOrigin) {
        public CompanyEvidence(UUID sourceRecordId, String fieldName, String sourceUrl,
                               String sourceType, String evidenceNote, OffsetDateTime observedAt) {
            this(sourceRecordId, fieldName, sourceUrl, sourceType, evidenceNote, observedAt,
                    EvidenceNoteParser.parse(evidenceNote).orElse(null));
        }

        private CompanyEvidence(UUID sourceRecordId, String fieldName, String sourceUrl,
                                String sourceType, String evidenceNote, OffsetDateTime observedAt,
                                EvidenceNoteParser.ParsedEvidence parsed) {
            this(sourceRecordId, fieldName,
                    parsed == null ? sourceUrl : EvidenceNoteParser.firstNonBlank(parsed.sourceUrl(), sourceUrl),
                    parsed == null ? sourceType : EvidenceNoteParser.firstNonBlank(parsed.sourceType(), sourceType),
                    evidenceNote, observedAt,
                    parsed == null ? null : parsed.factType(),
                    parsed == null ? null : parsed.value(),
                    parsed == null ? null : parsed.verificationStatus(),
                    parsed == null ? null : parsed.evidenceOrigin());
        }

        public boolean isEligibleForAutomaticUse() {
            return EvidenceNoteParser.isAutomaticUseAllowed(verificationStatus);
        }
    }
}
