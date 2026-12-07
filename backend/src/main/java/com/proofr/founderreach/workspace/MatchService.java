package com.proofr.founderreach.workspace;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.proofr.founderreach.discovery.DiscoveryCandidate;
import com.proofr.founderreach.profile.ProfileResponse;
import com.proofr.founderreach.profile.ProfileService;
import com.proofr.founderreach.workspace.DatabaseCandidate.FounderProfileFact;
import java.net.URI;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class MatchService {
    private final ProfileService profileService;
    private final CandidateDatabaseService candidateService;
    private final CandidateFounderMatchingEngine matchingEngine;
    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    public MatchService(ProfileService profileService, CandidateDatabaseService candidateService,
                        CandidateFounderMatchingEngine matchingEngine, JdbcTemplate jdbc,
                        ObjectMapper objectMapper) {
        this.profileService = profileService;
        this.candidateService = candidateService;
        this.matchingEngine = matchingEngine;
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public List<FounderMatch> matches() {
        ProfileResponse profile = requireProfile();
        List<ScoredFounder> scored = scoreEligibleFounders(profile);
        List<FounderMatch> results = scored.stream().map(this::toFounderMatch).toList();
        for (FounderMatch result : results) persist(profile.id(), result);
        return results;
    }

    @Transactional(readOnly = true)
    public List<DiscoveryCandidate> sharedRecommendations() {
        ProfileResponse profile = requireProfile();
        return scoreEligibleFounders(profile).stream().map(this::toDiscoveryCandidate).toList();
    }

    private ProfileResponse requireProfile() {
        ProfileResponse profile = profileService.getProfile();
        if (profile == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Build and save your profile before matching founders.");
        }
        return profile;
    }

    private List<ScoredFounder> scoreEligibleFounders(ProfileResponse profile) {
        List<ScoredFounder> results = new ArrayList<>();
        for (DatabaseCandidate candidate : candidateService.listSharedDiscoverable()) {
            if (!eligible(candidate)) continue;
            results.add(new ScoredFounder(candidate, matchingEngine.score(profile, candidate)));
        }
        results.sort(Comparator.comparingInt((ScoredFounder item) -> item.assessment().score()).reversed()
                .thenComparing(item -> normalize(item.candidate().companyName()))
                .thenComparing(item -> normalize(item.candidate().founderName()))
                .thenComparing(item -> item.candidate().founderId().toString()));
        return List.copyOf(results);
    }

    private static boolean eligible(DatabaseCandidate candidate) {
        if ("REJECTED".equalsIgnoreCase(candidate.recordStatus())) return false;
        if ("NEEDS_REVIEW".equalsIgnoreCase(candidate.identityStatus())
                || "UNRESOLVED".equalsIgnoreCase(candidate.identityStatus())
                || "NON_PERSON".equalsIgnoreCase(candidate.identityStatus())) return false;
        return !"NEEDS_DISPUTE_REVIEW".equalsIgnoreCase(candidate.sourceReviewStatus());
    }

    private FounderMatch toFounderMatch(ScoredFounder scored) {
        DatabaseCandidate candidate = scored.candidate();
        MatchAssessment assessment = scored.assessment();
        return new FounderMatch(candidate.startupId(), candidate.founderId(), candidate.companyName(),
                candidate.websiteUrl(), candidate.industry(), candidate.location(), candidate.companyDescription(),
                candidate.recordStatus(), candidate.companyStatus(), candidate.founderName(),
                candidate.founderRole(), candidate.founderProfileUrl(), assessment.score(),
                dimensionScore(assessment, "industryInterest"), dimensionScore(assessment, "skillsExpertise"),
                0, dimensionScore(assessment, "location"), assessment.topCommonalities(),
                candidate.savedByCurrentUser(), assessment);
    }

    private DiscoveryCandidate toDiscoveryCandidate(ScoredFounder scored) {
        DatabaseCandidate candidate = scored.candidate();
        MatchAssessment assessment = scored.assessment();
        FounderEmail email = founderEmail(candidate);
        List<String> expertise = candidate.founderProfileFacts().stream()
                .filter(fact -> isExpertiseFact(fact.factType()))
                .map(fact -> fact.value())
                .filter(value -> value != null && !value.isBlank())
                .distinct()
                .toList();
        return new DiscoveryCandidate(candidate.startupId().toString(), candidate.companyName(),
                candidate.companyDescription(), candidate.industry(), candidate.location(),
                "",
                candidate.founderName(), candidate.identityStatus(), candidate.founderDescription(),
                "", candidate.websiteUrl(), candidate.websiteUrl(), assessment.topCommonalities(),
                candidate.sourceReviewStatus(), candidate.founderId().toString(),
                candidate.savedByCurrentUser(), assessment, candidate.founderRole(),
                email.address(), email.sourceUrl(), email.status(), email.usable(), expertise);
    }

    private static FounderEmail founderEmail(DatabaseCandidate candidate) {
        FounderEmail storedEmail = new FounderEmail(candidate.founderEmail(),
                candidate.emailSource(), candidate.emailStatus(),
                isUsableFounderEmail(candidate.founderEmail(), candidate.emailSource(), candidate.emailStatus()));
        if (storedEmail.usable()) return storedEmail;

        for (ContactRecord contact : candidate.contacts()) {
            if (!"FOUNDER".equalsIgnoreCase(contact.ownerType())) continue;
            if (isUsableFounderEmail(contact.email(), contact.sourceUrl(), contact.verificationStatus())) {
                return new FounderEmail(contact.email(), contact.sourceUrl(),
                        contact.verificationStatus(), true);
            }
        }
        if (candidate.founderEmail() != null && !candidate.founderEmail().isBlank()) return storedEmail;
        return candidate.contacts().stream()
                .filter(contact -> "FOUNDER".equalsIgnoreCase(contact.ownerType()))
                .findFirst()
                .map(contact -> new FounderEmail(contact.email(), contact.sourceUrl(),
                        contact.verificationStatus(), false))
                .orElse(new FounderEmail(null, null, null, false));
    }

    private static boolean isUsableFounderEmail(String email, String sourceUrl, String status) {
        if (email == null || !email.trim().matches(
                "(?i)[a-z0-9.!#$%&'*+/=?^_`{|}~-]+@[a-z0-9](?:[a-z0-9-]*[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]*[a-z0-9])?)+")) return false;
        if (sourceUrl == null || sourceUrl.isBlank()) return false;
        try {
            URI source = URI.create(sourceUrl.trim());
            if (!("http".equalsIgnoreCase(source.getScheme()) || "https".equalsIgnoreCase(source.getScheme()))
                    || source.getHost() == null || source.getUserInfo() != null) return false;
        } catch (IllegalArgumentException exception) {
            return false;
        }
        return !Set.of("BOUNCED", "NOT_FOUND", "NOT_RESEARCHED", "RESEARCH_FAILED", "RESEARCHING")
                .contains(status == null ? "" : status.trim().toUpperCase(Locale.ROOT));
    }

    private static boolean isExpertiseFact(String factType) {
        String normalized = factType == null ? "" : factType.trim().toLowerCase(Locale.ROOT);
        return normalized.contains("expertise") || normalized.contains("skill")
                || normalized.equals("professional_focus") || normalized.equals("professional_interest");
    }

    private static int dimensionScore(MatchAssessment assessment, String key) {
        return assessment.dimensions().stream().filter(dimension -> key.equals(dimension.key()))
                .mapToInt(dimension -> dimension.score()).findFirst().orElse(0);
    }

    private void persist(UUID profileId, FounderMatch match) {
        Map<String, Object> explanation = new LinkedHashMap<>();
        explanation.put("reasons", match.reasons());
        explanation.put("assessment", match.matchAssessment());
        explanation.put("method", "deterministic_candidate_founder_evidence_v2");
        String json;
        try {
            json = objectMapper.writeValueAsString(explanation);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Could not encode match explanation", ex);
        }
        jdbc.update("""
                INSERT INTO match_result(candidate_profile_id, founder_id, total_score, explanation)
                VALUES (?, ?, ?, ?::jsonb)
                ON CONFLICT (candidate_profile_id, founder_id) DO UPDATE
                SET total_score = EXCLUDED.total_score, explanation = EXCLUDED.explanation, created_at = now()
                """, profileId, match.founderId(), match.score(), json);
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private record ScoredFounder(DatabaseCandidate candidate, MatchAssessment assessment) {}
    private record FounderEmail(String address, String sourceUrl, String status, boolean usable) {}
}
