package com.proofr.founderreach.workspace;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

final class EvidenceNoteParser {
    private static final Logger logger = LoggerFactory.getLogger(EvidenceNoteParser.class);
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final Set<String> EXCLUDED_STATUSES = Set.of("NEEDS_REVIEW", "DISPUTED");

    private EvidenceNoteParser() {}

    static Optional<ParsedEvidence> parse(String note) {
        if (note == null || note.isBlank()) return Optional.empty();
        String trimmed = note.trim();
        return trimmed.startsWith("{") ? parseJson(trimmed) : parseLegacy(trimmed);
    }

    static boolean isAutomaticUseAllowed(String verificationStatus) {
        return !EXCLUDED_STATUSES.contains(verificationStatus == null
                ? "" : verificationStatus.trim().toUpperCase(Locale.ROOT));
    }

    static String firstNonBlank(String preferred, String fallback) {
        return preferred == null || preferred.isBlank() ? fallback : preferred;
    }

    private static Optional<ParsedEvidence> parseJson(String note) {
        JsonNode node;
        try {
            node = OBJECT_MAPPER.readTree(note);
        } catch (JsonProcessingException exception) {
            logger.warn("Skipping malformed JSON evidence note.");
            return Optional.empty();
        }
        if (node == null || !node.isObject()) return Optional.empty();

        String factType = text(node, "fact_type");
        String value = firstNonBlank(text(node, "value"), text(node, "fact_value"));
        if (isBlank(factType) || isBlank(value)) return Optional.empty();
        return Optional.of(new ParsedEvidence(factType, value,
                text(node, "source_url"), text(node, "source_type"),
                text(node, "verification_status"), jsonOrigin(node)));
    }

    private static Optional<ParsedEvidence> parseLegacy(String note) {
        String factTypeMarker = "fact_type=";
        String valueMarker = "; value=";
        int factTypeStart = note.indexOf(factTypeMarker);
        int valueStart = factTypeStart < 0
                ? -1 : note.indexOf(valueMarker, factTypeStart + factTypeMarker.length());
        if (factTypeStart < 0 || valueStart < 0) {
            if (note.contains("fact_type=")) logger.warn("Skipping incomplete legacy evidence note.");
            return Optional.empty();
        }
        String factType = note.substring(factTypeStart + factTypeMarker.length(), valueStart);
        String value = note.substring(valueStart + valueMarker.length());
        if (isBlank(factType) || isBlank(value)) return Optional.empty();
        return Optional.of(new ParsedEvidence(factType, value, null, null,
                markerValue(note, "verification_status=", ";"), legacyOrigin(note)));
    }

    private static String jsonOrigin(JsonNode node) {
        return firstNonBlank(text(node, "evidence_origin"),
                firstNonBlank(text(node, "dataset_name"),
                        firstNonBlank(text(node, "dataset_version"), text(node, "source_id"))));
    }

    private static String legacyOrigin(String note) {
        List<String> provenance = new ArrayList<>();
        addMarker(provenance, note, "dataset_version=");
        addMarker(provenance, note, "dataset_accessed_date=");
        addMarker(provenance, note, "dataset_id=");
        return provenance.isEmpty() ? null : String.join("; ", provenance);
    }

    private static void addMarker(List<String> provenance, String note, String marker) {
        String value = markerValue(note, marker, ";");
        if (!isBlank(value)) provenance.add(marker + value);
    }

    private static String markerValue(String note, String startMarker, String endMarker) {
        int start = note.indexOf(startMarker);
        if (start < 0) return null;
        start += startMarker.length();
        int end = endMarker == null ? note.length() : note.indexOf(endMarker, start);
        if (end < 0) return null;
        String value = note.substring(start, end).trim();
        return value.isEmpty() ? null : value;
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull() || !value.isValueNode()) return null;
        String text = value.asText();
        return text.isBlank() ? null : text.trim();
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    record ParsedEvidence(String factType, String value, String sourceUrl, String sourceType,
                          String verificationStatus, String evidenceOrigin) {}
}
