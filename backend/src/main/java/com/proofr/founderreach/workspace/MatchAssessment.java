package com.proofr.founderreach.workspace;

import java.util.List;

public record MatchAssessment(
        int score,
        String category,
        String categoryLabel,
        List<DimensionScore> dimensions,
        EvidenceCoverage evidenceCoverage,
        List<String> topCommonalities,
        List<String> missingData,
        List<String> candidateProfileGaps) {

    public record DimensionScore(String key, String label, int score, int maximum,
                                 List<String> supportingReasons,
                                 List<EvidenceLink> evidence,
                                 List<String> missingData) {}

    public record EvidenceLink(String factType, String value, String sourceType,
                               String sourceUrl) {}

    public record EvidenceCoverage(int availableDimensions, int totalDimensions,
                                   List<String> unavailableDimensions) {}
}
