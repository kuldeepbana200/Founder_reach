package com.proofr.founderreach.discovery;

import com.proofr.founderreach.auth.CurrentUserService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DiscoverySearchService {
    private final JdbcTemplate jdbc;
    private final CurrentUserService currentUserService;

    public DiscoverySearchService(JdbcTemplate jdbc, CurrentUserService currentUserService) {
        this.jdbc = jdbc;
        this.currentUserService = currentUserService;
    }

    @Transactional(readOnly = true)
    public DiscoverySearchTypes.SearchResponse unified(String query, String type, String industry,
                                                        String location, String role, String skill,
                                                        int limit) {
        String text = query == null ? "" : query.trim();
        if (text.isBlank() && industry == null && location == null) {
            return new DiscoverySearchTypes.SearchResponse(text, List.of(), List.of(), 0);
        }
        currentUserService.requireUser();
        String normalized = text.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim();
        int resultLimit = Math.max(1, Math.min(limit, 50));

        List<DiscoverySearchTypes.SearchResult> companies = new ArrayList<>();
        if (!"FOUNDERS".equalsIgnoreCase(type)) {
            companies.addAll(jdbc.query("""
                    SELECT s.id::text startup_id, s.name, s.description, s.industry, s.location, s.website_url
                    FROM startup s
                    LEFT JOIN company_alias ca ON ca.startup_id = s.id
                    WHERE s.owner_user_id IS NULL
                      AND EXISTS (SELECT 1 FROM founder cf
                                  WHERE cf.startup_id = s.id AND cf.curated_discoverable = TRUE)
                      AND (? = '' OR lower(s.name) LIKE ? OR s.normalized_name LIKE ?
                           OR lower(coalesce(s.description,'')) LIKE ?
                           OR lower(coalesce(s.industry,'')) LIKE ?
                           OR lower(coalesce(s.location,'')) LIKE ?
                           OR lower(coalesce(s.domain,'')) LIKE ?
                           OR coalesce(ca.normalized_alias,'') LIKE ?)
                      AND (? = '' OR lower(coalesce(s.industry,'')) LIKE ?)
                      AND (? = '' OR lower(coalesce(s.location,'')) LIKE ?)
                    GROUP BY s.id
                    ORDER BY CASE WHEN lower(s.name) = ? THEN 0
                                  WHEN s.normalized_name = ?
                                       OR EXISTS (SELECT 1 FROM company_alias exact_alias
                                                  WHERE exact_alias.startup_id=s.id
                                                    AND exact_alias.normalized_alias=?) THEN 0
                                  WHEN lower(s.name) LIKE ? THEN 1
                                  ELSE 2 END,
                             greatest(
                               similarity(lower(s.name), ?),
                               similarity(coalesce(s.normalized_name,''), ?)
                             ) DESC
                    LIMIT ?
                    """,
                    (rs, row) -> new DiscoverySearchTypes.SearchResult(
                            "COMPANY", rs.getString("startup_id"),
                            rs.getString("name"), rs.getString("description"),
                            rs.getString("industry"), rs.getString("location"), "",
                            "", "UNRESOLVED", rs.getString("website_url"), rs.getString("website_url"),
                            1.0),
                    text, "%" + text.toLowerCase(Locale.ROOT) + "%", "%" + normalized + "%",
                    "%" + text.toLowerCase(Locale.ROOT) + "%",
                    "%" + text.toLowerCase(Locale.ROOT) + "%",
                    "%" + text.toLowerCase(Locale.ROOT) + "%",
                    "%" + text.toLowerCase(Locale.ROOT) + "%",
                    "%" + normalized + "%",
                    blank(industry), "%" + blank(industry).toLowerCase(Locale.ROOT) + "%",
                    blank(location), "%" + blank(location).toLowerCase(Locale.ROOT) + "%",
                    text.toLowerCase(Locale.ROOT), normalized, normalized,
                    text.toLowerCase(Locale.ROOT) + "%", text.toLowerCase(Locale.ROOT),
                    normalized, resultLimit));
        }

        if (!"FOUNDERS".equalsIgnoreCase(type) && !text.isBlank()) {
            List<DiscoverySearchTypes.SearchResult> savedFounders = jdbc.query("""
                    SELECT s.id::text startup_id, s.name, s.description, s.industry, s.location,
                           s.website_url, f.id::text founder_record_id,
                           CASE WHEN f.identity_status IN ('NEEDS_REVIEW', 'UNRESOLVED', 'NON_PERSON')
                                THEN 'Founder information unavailable' ELSE f.full_name END founder_name,
                           f.identity_status, f.source_review_status
                    FROM startup s JOIN founder f ON f.startup_id=s.id
                    WHERE s.owner_user_id IS NULL AND f.curated_discoverable = TRUE
                      AND (?='' OR lower(s.name) LIKE ? OR s.normalized_name LIKE ?
                           OR lower(coalesce(s.description,'')) LIKE ?
                           OR lower(coalesce(s.industry,'')) LIKE ?
                           OR lower(coalesce(s.location,'')) LIKE ?
                           OR lower(coalesce(s.domain,'')) LIKE ?
                           OR EXISTS (SELECT 1 FROM company_alias ca WHERE ca.startup_id=s.id
                                      AND coalesce(ca.normalized_alias,'') LIKE ?))
                      AND (?='' OR lower(coalesce(s.industry,'')) LIKE ?)
                      AND (?='' OR lower(coalesce(s.location,'')) LIKE ?)
                    ORDER BY CASE WHEN lower(s.name)=? THEN 0
                                  WHEN s.normalized_name=? OR EXISTS (
                                      SELECT 1 FROM company_alias exact_alias
                                      WHERE exact_alias.startup_id=s.id
                                        AND exact_alias.normalized_alias=?) THEN 0
                                  WHEN lower(s.name) LIKE ? THEN 1 ELSE 2 END,
                             lower(s.name), lower(f.full_name)
                    LIMIT ?
                    """,
                    (rs, row) -> new DiscoverySearchTypes.SearchResult(
                            "COMPANY", rs.getString("startup_id"), rs.getString("name"),
                            rs.getString("description"), rs.getString("industry"), rs.getString("location"),
                            rs.getString("founder_name"), rs.getString("founder_record_id"),
                            rs.getString("identity_status"), rs.getString("website_url"),
                            rs.getString("website_url"),
                            1.0, rs.getString("source_review_status")),
                    text, "%" + text.toLowerCase(Locale.ROOT) + "%", "%" + normalized + "%",
                    "%" + text.toLowerCase(Locale.ROOT) + "%", "%" + text.toLowerCase(Locale.ROOT) + "%",
                    "%" + text.toLowerCase(Locale.ROOT) + "%", "%" + text.toLowerCase(Locale.ROOT) + "%",
                    "%" + normalized + "%",
                    blank(industry), "%" + blank(industry).toLowerCase(Locale.ROOT) + "%",
                    blank(location), "%" + blank(location).toLowerCase(Locale.ROOT) + "%",
                    text.toLowerCase(Locale.ROOT), normalized, normalized,
                    text.toLowerCase(Locale.ROOT) + "%", resultLimit);
            if (!savedFounders.isEmpty()) {
                companies.removeIf(local -> savedFounders.stream().anyMatch(founder ->
                        (!blank(local.entityId()).isBlank() && local.entityId().equals(founder.entityId()))
                                || normalize(local.name()).equals(normalize(founder.name()))));
                companies.addAll(savedFounders);
            }
        }

        List<DiscoverySearchTypes.SearchResult> founders = new ArrayList<>();
        if (!"COMPANIES".equalsIgnoreCase(type) && !text.isBlank()) {
            founders.addAll(jdbc.query("""
                    SELECT f.id, CASE WHEN f.identity_status IN ('NEEDS_REVIEW', 'UNRESOLVED', 'NON_PERSON')
                                      THEN 'Founder information unavailable' ELSE f.full_name END founder_name,
                           f.identity_status,
                           CASE WHEN f.identity_status IN ('NEEDS_REVIEW', 'UNRESOLVED', 'NON_PERSON')
                                THEN NULL ELSE f.role END founder_role,
                           CASE WHEN f.identity_status IN ('NEEDS_REVIEW', 'UNRESOLVED', 'NON_PERSON')
                                THEN NULL ELSE f.public_description END founder_description,
                           CASE WHEN f.identity_status IN ('NEEDS_REVIEW', 'UNRESOLVED', 'NON_PERSON')
                                THEN NULL ELSE f.public_profile_url END founder_profile_url,
                           f.source_review_status,
                           s.name company_name, s.description company_description,
                           s.industry, s.location, s.website_url
                    FROM founder f JOIN startup s ON s.id = f.startup_id
                    WHERE s.owner_user_id IS NULL AND f.curated_discoverable = TRUE
                      AND (lower(f.full_name) LIKE ? OR lower(coalesce(f.role,'')) LIKE ?
                           OR lower(coalesce(f.public_description,'')) LIKE ?
                      OR lower(s.name) LIKE ?
                      OR lower(coalesce(s.domain,'')) LIKE ?)
                    ORDER BY CASE WHEN lower(f.full_name) = ? THEN 0
                                  WHEN lower(f.full_name) LIKE ? THEN 1
                                  ELSE 2 END,
                             similarity(lower(f.full_name), ?) DESC
                    LIMIT ?
                    """,
                    (rs, row) -> new DiscoverySearchTypes.SearchResult(
                            "FOUNDER", rs.getObject("id").toString(), rs.getString("founder_name"),
                            rs.getString("founder_description"), rs.getString("industry"),
                            rs.getString("location"), rs.getString("founder_name"),
                            rs.getObject("id").toString(), rs.getString("identity_status"), rs.getString("website_url"),
                            rs.getString("founder_profile_url"), 1.0,
                            rs.getString("source_review_status")),
                    "%" + text.toLowerCase(Locale.ROOT) + "%",
                    "%" + text.toLowerCase(Locale.ROOT) + "%",
                    "%" + text.toLowerCase(Locale.ROOT) + "%",
                    "%" + text.toLowerCase(Locale.ROOT) + "%",
                    "%" + text.toLowerCase(Locale.ROOT) + "%",
                    text.toLowerCase(Locale.ROOT),
                    text.toLowerCase(Locale.ROOT) + "%",
                    text.toLowerCase(Locale.ROOT), resultLimit));
        }

        String publicSearchStatus = text.isBlank() ? "NOT_RUN" : "DISABLED";

        LinkedHashMap<String, DiscoverySearchTypes.SearchResult> unique = new LinkedHashMap<>();
        companies.forEach(result -> unique.putIfAbsent(
                "C:" + result.entityId() + ":"
                        + (!blank(result.founderId()).isBlank()
                                ? result.founderId() : normalize(result.founderName())), result));
        founders.forEach(result -> unique.putIfAbsent("F:" + normalize(result.name()), result));
        List<DiscoverySearchTypes.SearchResult> finalCompanies = unique.values().stream()
                .filter(result -> "COMPANY".equals(result.kind())).limit(resultLimit).toList();
        List<DiscoverySearchTypes.SearchResult> finalFounders = unique.values().stream()
                .filter(result -> "FOUNDER".equals(result.kind())).limit(resultLimit).toList();
        return new DiscoverySearchTypes.SearchResponse(text, finalCompanies, finalFounders,
                finalCompanies.size() + finalFounders.size(), publicSearchStatus);
    }

    private static String blank(String value) { return value == null ? "" : value.trim(); }
    private static String normalize(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim();
    }
}
