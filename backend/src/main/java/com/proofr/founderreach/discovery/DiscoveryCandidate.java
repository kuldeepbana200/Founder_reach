package com.proofr.founderreach.discovery;

import com.proofr.founderreach.workspace.MatchAssessment;
import java.util.List;

public record DiscoveryCandidate(
        String entityId,
        String name,
        String description,
        String industry,
        String location,
        String founderEntityId,
        String founderName,
        String founderIdentityStatus,
        String founderDescription,
        String inception,
        String websiteUrl,
        String sourceUrl,
        List<String> matchReasons,
        String founderSourceReviewStatus,
        String founderRecordId,
        boolean savedByCurrentUser,
        MatchAssessment matchAssessment,
        String founderRole,
        String founderEmail,
        String founderEmailSourceUrl,
        String founderEmailStatus,
        boolean hasUsableFounderEmail,
        List<String> founderExpertise) {

    public DiscoveryCandidate(String entityId, String name, String description, String industry,
                              String location, String founderEntityId, String founderName,
                              String founderIdentityStatus, String founderDescription, String inception,
                              String websiteUrl, String sourceUrl, List<String> matchReasons,
                              String founderSourceReviewStatus, String founderRecordId,
                              boolean savedState) {
        this(entityId, name, description, industry, location, founderEntityId, founderName,
                founderIdentityStatus, founderDescription, inception, websiteUrl, sourceUrl,
                matchReasons, founderSourceReviewStatus, founderRecordId, savedState, null,
                null, null, null, null, false, List.of());
    }

    public DiscoveryCandidate(String entityId, String name, String description, String industry,
                              String location, String founderEntityId, String founderName,
                              String founderIdentityStatus, String founderDescription, String inception,
                              String websiteUrl, String sourceUrl, List<String> matchReasons,
                              String founderSourceReviewStatus, String founderRecordId) {
        this(entityId, name, description, industry, location, founderEntityId, founderName,
                founderIdentityStatus, founderDescription, inception, websiteUrl, sourceUrl,
                matchReasons, founderSourceReviewStatus, founderRecordId, false, null,
                null, null, null, null, false, List.of());
    }

    public DiscoveryCandidate(String entityId, String name, String description, String industry,
                              String location, String founderEntityId, String founderName,
                              String founderIdentityStatus, String founderDescription, String inception,
                              String websiteUrl, String sourceUrl, List<String> matchReasons) {
        this(entityId, name, description, industry, location, founderEntityId, founderName,
                founderIdentityStatus, founderDescription, inception, websiteUrl, sourceUrl,
                matchReasons, "", "", false, null, null, null, null, null, false, List.of());
    }
}
