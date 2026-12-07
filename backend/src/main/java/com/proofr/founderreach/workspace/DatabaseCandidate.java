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
                                     OffsetDateTime observedAt) {}

    public record CompanyEvidence(UUID sourceRecordId, String fieldName, String sourceUrl,
                                  String sourceType, String evidenceNote,
                                  OffsetDateTime observedAt) {
        public String factType() {
            return markerValue(evidenceNote, "fact_type=", "; value=");
        }

        public String value() {
            int valueStart = evidenceNote == null ? -1 : evidenceNote.indexOf("; value=");
            return valueStart < 0 ? null : evidenceNote.substring(valueStart + "; value=".length());
        }

        private static String markerValue(String note, String startMarker, String endMarker) {
            if (note == null) return null;
            int start = note.indexOf(startMarker);
            int end = start < 0 ? -1 : note.indexOf(endMarker, start + startMarker.length());
            return start < 0 || end < 0 ? null : note.substring(start + startMarker.length(), end);
        }
    }
}
