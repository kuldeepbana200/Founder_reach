package com.proofr.founderreach.workspace;

import java.util.List;
import java.util.UUID;

public record FounderMatch(
        UUID startupId,
        UUID founderId,
        String companyName,
        String websiteUrl,
        String industry,
        String location,
        String companyDescription,
        String recordStatus,
        String companyStatus,
        String founderName,
        String founderRole,
        String founderProfileUrl,
        int score,
        int industryScore,
        int skillScore,
        int roleScore,
        int locationScore,
        List<String> reasons,
        boolean savedByCurrentUser,
        MatchAssessment matchAssessment) {

    public FounderMatch(UUID startupId, UUID founderId, String companyName, String websiteUrl,
                        String industry, String location, String companyDescription,
                        String recordStatus, String companyStatus, String founderName,
                        String founderRole, String founderProfileUrl, int score,
                        int industryScore, int skillScore, int roleScore, int locationScore,
                        List<String> reasons, boolean savedByCurrentUser) {
        this(startupId, founderId, companyName, websiteUrl, industry, location, companyDescription,
                recordStatus, companyStatus, founderName, founderRole, founderProfileUrl, score,
                industryScore, skillScore, roleScore, locationScore, reasons, savedByCurrentUser, null);
    }
}
