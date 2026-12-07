package com.proofr.founderreach.discovery;

import java.util.List;

public final class DiscoverySearchTypes {
    private DiscoverySearchTypes() {}

    public record SearchResult(String kind, String entityId, String name, String description,
                               String industry, String location, String founderName,
                               String founderId, String founderIdentityStatus,
                               String websiteUrl, String sourceUrl, double matchRank,
                               String founderSourceReviewStatus) {
        public SearchResult(String kind, String entityId, String name, String description,
                            String industry, String location, String founderName,
                            String founderId, String founderIdentityStatus,
                            String websiteUrl, String sourceUrl, double matchRank) {
            this(kind, entityId, name, description, industry, location, founderName,
                    founderId, founderIdentityStatus, websiteUrl, sourceUrl, matchRank, null);
        }
    }

    public record SearchResponse(String query, List<SearchResult> companies,
                                 List<SearchResult> founders, int total, String publicSearchStatus) {
        public SearchResponse(String query, List<SearchResult> companies,
                              List<SearchResult> founders, int total) {
            this(query, companies, founders, total, "NOT_RUN");
        }
    }

    public record ImportResponse(int imported, int duplicates, int rejected, List<String> rejectedRecords) {}
}
