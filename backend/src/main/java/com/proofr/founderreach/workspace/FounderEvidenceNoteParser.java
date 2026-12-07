package com.proofr.founderreach.workspace;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.Locale;
import java.util.Set;

/**
 * Reads both legacy V19 text evidence notes and V28 master-seed JSON notes.
 * Legacy notes have no fact-level verification status; their existing behavior is preserved.
 */
final class FounderEvidenceNoteParser {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final Set<String> MATCHABLE_VERIFICATION_STATUSES = Set.of(
            "VERIFIED",
            "CORROBORATED",
            "PRIMARY_SOURCE_VERIFIED",
            "INSTITUTIONAL_SOURCE_VERIFIED",
            "INVESTOR_SOURCE_VERIFIED",
            "PRIMARY_AND_GOVERNMENT_SOURCE_VERIFIED",
            "FOUNDER_SOURCE_VERIFIED"
    );

    private FounderEvidenceNoteParser() {}

    static Parsed parse(String evidenceNote, String fallbackSourceType) {
        if (evidenceNote == null || evidenceNote.isBlank()) {
            return Parsed.empty(fallbackSourceType);
        }

        String trimmed = evidenceNote.stripLeading();
        if (trimmed.startsWith("{")) {
            try {
                JsonNode json = MAPPER.readTree(evidenceNote);
                if (json != null && json.isObject() && json.hasNonNull("fact_type")) {
                    String factType = text(json, "fact_type");
                    String value = text(json, "value");
                    if (value == null) {
                        value = text(json, "fact_value");
                    }
                    if (factType != null && value != null) {
                        String sourceType = text(json, "source_type");
                        return new Parsed(factType, value,
                                sourceType == null ? fallbackSourceType : sourceType,
                                text(json, "verification_status"),
                                text(json, "evidence_origin"));
                    }
                }
            } catch (IOException ignored) {
                // Non-fact source notes are allowed in source_record; legacy marker parsing follows.
            }
        }

        String factTypeMarker = "fact_type=";
        String valueMarker = "; value=";
        int factTypeStart = evidenceNote.indexOf(factTypeMarker);
        int valueStart = factTypeStart < 0 ? -1
                : evidenceNote.indexOf(valueMarker, factTypeStart + factTypeMarker.length());
        if (factTypeStart < 0 || valueStart < 0) {
            return Parsed.empty(fallbackSourceType);
        }

        int factTypeValueStart = factTypeStart + factTypeMarker.length();
        String factType = evidenceNote.substring(factTypeValueStart, valueStart).trim();
        String value = evidenceNote.substring(valueStart + valueMarker.length()).trim();
        if (factType.isBlank() || value.isBlank()) {
            return Parsed.empty(fallbackSourceType);
        }
        return new Parsed(factType, value, fallbackSourceType, null, null);
    }

    static boolean isEligibleVerificationStatus(String verificationStatus) {
        // Existing V19 records have no fact-level status. Preserve their prior matching behavior.
        if (verificationStatus == null || verificationStatus.isBlank()) {
            return true;
        }
        return MATCHABLE_VERIFICATION_STATUSES.contains(
                verificationStatus.trim().toUpperCase(Locale.ROOT));
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() || !value.isValueNode() ? null : value.asText();
    }

    record Parsed(String factType, String value, String sourceType,
                  String verificationStatus, String evidenceOrigin) {
        boolean isFact() {
            return factType != null && !factType.isBlank()
                    && value != null && !value.isBlank();
        }

        private static Parsed empty(String fallbackSourceType) {
            return new Parsed(null, null, fallbackSourceType, null, null);
        }
    }
}
