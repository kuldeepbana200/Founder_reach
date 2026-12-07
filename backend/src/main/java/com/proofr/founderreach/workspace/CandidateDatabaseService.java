package com.proofr.founderreach.workspace;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import com.proofr.founderreach.auth.CurrentUserService;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class CandidateDatabaseService {
    private final JdbcTemplate jdbc;
    private final CurrentUserService currentUserService;

    public CandidateDatabaseService(JdbcTemplate jdbc, CurrentUserService currentUserService) {
        this.jdbc = jdbc;
        this.currentUserService = currentUserService;
    }

    @Transactional(readOnly = true)
    public List<DatabaseCandidate> list() {
        UUID userId = currentUserService.requireUser().getId();
        return jdbc.query(selectSql() + """
                        WHERE s.owner_user_id = ?
                           OR (s.owner_user_id IS NULL AND EXISTS (
                               SELECT 1 FROM user_saved_founder usf
                               WHERE usf.user_id = ? AND usf.founder_id = f.id
                           ))
                        ORDER BY s.name, f.full_name
                        """, (rs, row) -> map(rs), userId, userId, userId)
                .stream().map(this::withSourcesAndContacts).toList();
    }

    @Transactional(readOnly = true)
    public List<DatabaseCandidate> listSharedDiscoverable() {
        UUID userId = currentUserService.requireUser().getId();
        return jdbc.query(selectSql() + """
                        WHERE s.owner_user_id IS NULL AND f.curated_discoverable = TRUE
                        ORDER BY s.name, f.full_name
                        """, (rs, row) -> map(rs), userId)
                .stream().map(candidate -> withSourcesAndContacts(candidate, true)).toList();
    }

    @Transactional(readOnly = true)
    public DatabaseCandidate get(UUID founderId) {
        return get(founderId, false);
    }

    @Transactional(readOnly = true)
    public DatabaseCandidate getSavedForCurrentUser(UUID founderId) {
        UUID userId = currentUserService.requireUser().getId();
        List<DatabaseCandidate> candidates = jdbc.query(selectSql() + """
                WHERE f.id = ?
                  AND (s.owner_user_id = ?
                       OR (s.owner_user_id IS NULL AND EXISTS (
                           SELECT 1 FROM user_saved_founder usf
                           WHERE usf.user_id = ? AND usf.founder_id = f.id
                       )))
                """, (rs, row) -> map(rs), userId, founderId, userId, userId);
        if (candidates.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Saved founder was not found.");
        }
        return withSourcesAndContacts(candidates.get(0), true);
    }

    @Transactional(readOnly = true)
    public DatabaseCandidate getDiscoverable(UUID founderId) {
        return get(founderId, true);
    }

    private DatabaseCandidate get(UUID founderId, boolean discoverableOnly) {
        UUID userId = currentUserService.requireUser().getId();
        String sharedFounderPredicate = discoverableOnly
                ? "s.owner_user_id IS NULL AND f.curated_discoverable = TRUE"
                : "(s.owner_user_id = ? OR s.owner_user_id IS NULL)";
        String sql = selectSql() + """
                WHERE (%s) AND f.id = ?
                """.formatted(sharedFounderPredicate);
        List<DatabaseCandidate> candidates = discoverableOnly
                ? jdbc.query(sql, (rs, row) -> map(rs), userId, founderId)
                : jdbc.query(sql, (rs, row) -> map(rs), userId, userId, founderId);
        if (candidates.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Saved founder was not found.");
        return withSourcesAndContacts(candidates.get(0), true);
    }

    @Transactional
    public void saveSharedFounder(UUID founderId) {
        UUID userId = currentUserService.requireUser().getId();
        Boolean eligible = jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1
                    FROM founder f JOIN startup s ON s.id = f.startup_id
                    WHERE f.id = ? AND s.owner_user_id IS NULL
                      AND f.curated_discoverable = TRUE
                )
                """, Boolean.class, founderId);
        if (!Boolean.TRUE.equals(eligible)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                    "This founder is not available to save.");
        }
        jdbc.update("""
                INSERT INTO user_saved_founder(user_id, founder_id)
                VALUES (?, ?)
                ON CONFLICT (user_id, founder_id) DO NOTHING
                """, userId, founderId);
    }

    @Transactional
    public void removeSharedFounderSave(UUID founderId) {
        UUID userId = currentUserService.requireUser().getId();
        jdbc.update("""
                DELETE FROM user_saved_founder
                WHERE user_id = ? AND founder_id = ?
                """, userId, founderId);
    }

    @Transactional
    public DatabaseCandidate addManual(ManualCandidateRequest request) {
        UUID userId = currentUserService.requireUser().getId();
        if (request.founderName().trim().matches("(?i)Q\\d+")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Resolve the founder's name from a source before saving the person record.");
        }
        String sourceUrl = request.sourceUrl().trim();
        if (!isHttpUrl(sourceUrl)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Add a valid official page URL.");
        String websiteUrl = request.websiteUrl() == null ? "" : request.websiteUrl().trim();
        if (!websiteUrl.isBlank() && !isHttpUrl(websiteUrl)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Company website must be a valid HTTP or HTTPS URL.");
        String profileUrl = request.founderProfileUrl() == null ? "" : request.founderProfileUrl().trim();
        if (!profileUrl.isBlank() && !isHttpUrl(profileUrl)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Founder profile URL must be a valid HTTP or HTTPS URL.");
        String emailSource = request.emailSource() == null ? "" : request.emailSource().trim();
        if (!emailSource.isBlank() && !isHttpUrl(emailSource)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Email source must be a valid HTTP or HTTPS URL.");
        List<UUID> existing = jdbc.query("""
                SELECT f.id FROM founder f JOIN startup s ON s.id = f.startup_id
                WHERE s.owner_user_id = ? AND lower(s.name) = lower(?) AND lower(f.full_name) = lower(?) LIMIT 1
                """, (rs, row) -> rs.getObject(1, UUID.class), userId, request.companyName().trim(), request.founderName().trim());
        if (!existing.isEmpty()) throw new ResponseStatusException(HttpStatus.CONFLICT, "This company and founder are already in your database.");
        UUID startupId = jdbc.queryForObject("""
                INSERT INTO startup(name, website_url, industry, location, description, record_status, owner_user_id)
                VALUES (?, ?, ?, ?, ?, 'CANDIDATE', ?) RETURNING id
                """, UUID.class, request.companyName().trim(), websiteUrl.isBlank() ? null : websiteUrl,
                blankToNull(request.industry()), blankToNull(request.location()), blankToNull(request.companyDescription()), userId);
        UUID founderId = jdbc.queryForObject("""
                INSERT INTO founder(startup_id, full_name, role, public_profile_url, public_description, email, email_source, email_status)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?) RETURNING id
                """, UUID.class, startupId, request.founderName().trim(), blankToNull(request.founderRole()),
                blankToNull(request.founderProfileUrl()), blankToNull(request.founderDescription()),
                blankToNull(request.founderEmail()), blankToNull(emailSource),
                request.founderEmail() == null || request.founderEmail().isBlank() ? "NOT_RESEARCHED" : "FOUND_UNVERIFIED");
        if (request.founderEmail() != null && !request.founderEmail().isBlank()) {
            jdbc.update("""
                    INSERT INTO contact_record(founder_id, email, owner_type, contact_type,
                        discovery_source, source_url, verification_status, verification_method, evidence)
                    VALUES (?, ?, 'FOUNDER', 'PROFESSIONAL', 'USER_PROVIDED', ?, 'FOUND_UNVERIFIED',
                        'USER_PROVIDED', 'Email entered by the user; mailbox ownership was not verified.')
                    ON CONFLICT DO NOTHING
                    """, founderId, request.founderEmail().trim().toLowerCase(java.util.Locale.ROOT),
                    blankToNull(emailSource));
        }
        jdbc.update("""
                INSERT INTO source_record(startup_id, field_name, source_url, source_kind, evidence_note)
                VALUES (?, 'manual_candidate_source', ?, 'USER_PROVIDED', ?)
                ON CONFLICT DO NOTHING
                """, startupId, sourceUrl, request.evidenceNote().trim());
        jdbc.update("""
                INSERT INTO source_record(founder_id, field_name, source_url, source_kind, evidence_note)
                VALUES (?, 'manual_founder_source', ?, 'USER_PROVIDED', ?)
                ON CONFLICT DO NOTHING
                """, founderId, sourceUrl, request.evidenceNote().trim());
        return get(founderId);
    }

    @Transactional
    public DatabaseCandidate review(UUID founderId, ReviewRequest request) {
        DatabaseCandidate candidate = get(founderId);
        UUID userId = currentUserService.requireUser().getId();
        Boolean ownedByCurrentUser = jdbc.queryForObject(
                "SELECT owner_user_id = ? FROM startup WHERE id = ?",
                Boolean.class, userId, candidate.startupId());
        if (!Boolean.TRUE.equals(ownedByCurrentUser)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Shared curated founder records cannot be reviewed or changed directly.");
        }
        String status = request.status().trim().toUpperCase();
        if (!status.equals("VERIFIED") && !status.equals("REJECTED")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose verified or rejected.");
        }
        String url = request.officialSourceUrl() == null ? "" : request.officialSourceUrl().trim();
        if (status.equals("VERIFIED") && !isHttpUrl(url)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Add a valid official company or founder source URL before verification.");
        }
        int updated = jdbc.update("UPDATE founder SET record_status = ?, updated_at = now() WHERE id = ?", status, founderId);
        if (updated == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Saved founder was not found.");
        if (status.equals("VERIFIED")) {
            jdbc.update("UPDATE startup SET record_status = 'VERIFIED', updated_at = now() WHERE id = (SELECT startup_id FROM founder WHERE id = ?)", founderId);
            jdbc.update("UPDATE founder SET verified_at = now(), identity_status = 'HUMAN_CONFIRMED', updated_at = now() WHERE id = ?", founderId);
        }
        if (status.equals("VERIFIED")) {
            jdbc.update("""
                    INSERT INTO source_record(startup_id, field_name, source_url, source_kind, evidence_note)
                    SELECT startup_id, 'official_source_review', ?, 'OFFICIAL', ? FROM founder WHERE id = ?
                    ON CONFLICT DO NOTHING
                    """, url, request.evidenceNote().trim(), founderId);
            jdbc.update("""
                    INSERT INTO source_record(founder_id, field_name, source_url, source_kind, evidence_note)
                    VALUES (?, 'official_founder_review', ?, 'OFFICIAL', ?)
                    ON CONFLICT DO NOTHING
                    """, founderId, url, request.evidenceNote().trim());
        } else {
            String rejectionSource = url;
            if (rejectionSource.isBlank()) {
                List<String> existingSources = jdbc.query("SELECT source_url FROM source_record WHERE founder_id = ? ORDER BY observed_at DESC LIMIT 1",
                        (rs, row) -> rs.getString(1), founderId);
                if (!existingSources.isEmpty()) rejectionSource = existingSources.get(0);
            }
            if (!rejectionSource.isBlank()) {
                jdbc.update("""
                        INSERT INTO source_record(founder_id, field_name, source_url, source_kind, evidence_note)
                        VALUES (?, 'rejection_review', ?, 'REVIEW', ?)
                        ON CONFLICT DO NOTHING
                        """, founderId, rejectionSource, request.evidenceNote().trim());
            }
        }
        return get(founderId);
    }

    private DatabaseCandidate withSourcesAndContacts(DatabaseCandidate candidate) {
        return withSourcesAndContacts(candidate, false);
    }

    private DatabaseCandidate withSourcesAndContacts(DatabaseCandidate candidate, boolean includeProfileFacts) {
        List<DatabaseCandidate.SourceRecord> sources = jdbc.query("""
                SELECT id, field_name, source_url, source_kind, evidence_note, observed_at
                FROM source_record WHERE startup_id = ? OR founder_id = ?
                ORDER BY observed_at DESC
                """, (rs, row) -> new DatabaseCandidate.SourceRecord(rs.getObject("id", UUID.class),
                rs.getString("field_name"), rs.getString("source_url"), rs.getString("source_kind"),
                rs.getString("evidence_note"), rs.getObject("observed_at", java.time.OffsetDateTime.class)),
                candidate.startupId(), candidate.founderId());
        List<ContactRecord> contacts = jdbc.query("""
                SELECT id, email, owner_type, contact_type, discovery_source, source_url,
                       source_title, discovered_at, verification_status, last_verified_at,
                       verification_method, evidence, confidence
                FROM contact_record
                WHERE founder_id = ? OR startup_id = ?
                ORDER BY discovered_at DESC
                """, (rs, row) -> new ContactRecord(
                rs.getObject("id", UUID.class), rs.getString("email"), rs.getString("owner_type"),
                rs.getString("contact_type"), rs.getString("discovery_source"), rs.getString("source_url"),
                rs.getString("source_title"), rs.getObject("discovered_at", java.time.OffsetDateTime.class),
                rs.getString("verification_status"), rs.getObject("last_verified_at", java.time.OffsetDateTime.class),
                rs.getString("verification_method"), rs.getString("evidence"),
                rs.getBigDecimal("confidence")), candidate.founderId(), candidate.startupId())
                .stream().filter(contact -> !"FOUNDER".equals(contact.ownerType())
                        || !isUnresolvedIdentity(candidate.identityStatus())).toList();
        List<DatabaseCandidate.FounderProfileFact> founderProfileFacts = includeProfileFacts
                ? getFounderProfileFacts(candidate.founderId()) : List.of();
        List<DatabaseCandidate.CompanyEvidence> companyEvidence = includeProfileFacts
                ? getCompanyEvidence(candidate.startupId()) : List.of();
        return new DatabaseCandidate(candidate.startupId(), candidate.founderId(), candidate.companyName(),
                candidate.websiteUrl(), candidate.companyDomain(), candidate.industry(), candidate.location(),
                candidate.companyDescription(), candidate.recordStatus(), candidate.companyStatus(),
                candidate.founderName(), candidate.identityStatus(), candidate.sourceReviewStatus(),
                candidate.curatedSeed(), candidate.founderRole(), candidate.founderDescription(), candidate.founderProfileUrl(),
                candidate.founderEmail(), candidate.emailSource(), candidate.emailStatus(), candidate.contactResearchStatus(),
                candidate.emailVerifiedAt(), candidate.lastVerifiedAt(), candidate.savedAt(), candidate.companyEntityId(),
                candidate.founderEntityId(), sources, contacts, founderProfileFacts, companyEvidence,
                candidate.savedByCurrentUser());
    }

    private List<DatabaseCandidate.CompanyEvidence> getCompanyEvidence(UUID startupId) {
        return jdbc.query("""
                SELECT id, field_name, source_url, source_kind, evidence_note, observed_at
                FROM source_record
                WHERE startup_id = ? AND founder_id IS NULL
                ORDER BY observed_at DESC, field_name
                """, (rs, row) -> new DatabaseCandidate.CompanyEvidence(
                rs.getObject("id", UUID.class), rs.getString("field_name"),
                rs.getString("source_url"), rs.getString("source_kind"),
                rs.getString("evidence_note"),
                rs.getObject("observed_at", java.time.OffsetDateTime.class)), startupId)
                .stream().filter(DatabaseCandidate.CompanyEvidence::isEligibleForAutomaticUse).toList();
    }

    private List<DatabaseCandidate.FounderProfileFact> getFounderProfileFacts(UUID founderId) {
        List<DatabaseCandidate.SourceRecord> storedFacts = jdbc.query("""
                SELECT id, field_name, source_url, source_kind, evidence_note, observed_at
                FROM source_record
                WHERE founder_id = ? AND startup_id IS NULL
                  AND (left(field_name, 13) = 'curated_fact_'
                       OR left(field_name, 12) = 'master_fact_')
                ORDER BY observed_at DESC, field_name
                """, (rs, row) -> new DatabaseCandidate.SourceRecord(
                rs.getObject("id", UUID.class), rs.getString("field_name"),
                rs.getString("source_url"), rs.getString("source_kind"),
                rs.getString("evidence_note"), rs.getObject("observed_at", java.time.OffsetDateTime.class)),
                founderId);
        Map<UUID, DatabaseCandidate.FounderProfileFact> uniqueFacts = new LinkedHashMap<>();
        for (DatabaseCandidate.SourceRecord source : storedFacts) {
            parseFounderProfileFact(source).ifPresent(fact ->
                    uniqueFacts.putIfAbsent(fact.sourceRecordId(), fact));
        }
        return List.copyOf(uniqueFacts.values());
    }

    private static Optional<DatabaseCandidate.FounderProfileFact> parseFounderProfileFact(
            DatabaseCandidate.SourceRecord source) {
        Optional<EvidenceNoteParser.ParsedEvidence> parsed = EvidenceNoteParser.parse(source.evidenceNote());
        if (parsed.isEmpty()) return Optional.empty();
        EvidenceNoteParser.ParsedEvidence evidence = parsed.get();
        String sourceUrl = EvidenceNoteParser.firstNonBlank(evidence.sourceUrl(), source.sourceUrl());
        String sourceType = EvidenceNoteParser.firstNonBlank(evidence.sourceType(), source.sourceKind());
        if (!EvidenceNoteParser.isAutomaticUseAllowed(evidence.verificationStatus())
                || evidence.factType() == null || evidence.value() == null
                || sourceUrl == null || sourceUrl.isBlank()
                || sourceType == null || sourceType.isBlank()) return Optional.empty();
        return Optional.of(new DatabaseCandidate.FounderProfileFact(source.id(), source.fieldName(),
                evidence.factType(), evidence.value(), sourceUrl, sourceType, source.observedAt(),
                evidence.verificationStatus(), evidence.evidenceOrigin()));
    }

    private static DatabaseCandidate map(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new DatabaseCandidate(rs.getObject("startup_id", UUID.class), rs.getObject("founder_id", UUID.class),
                rs.getString("company_name"), rs.getString("website_url"), rs.getString("company_domain"),
                rs.getString("industry"), rs.getString("location"),
                rs.getString("company_description"), rs.getString("founder_status"), rs.getString("company_status"), rs.getString("founder_name"),
                rs.getString("identity_status"), rs.getString("source_review_status"), rs.getBoolean("curated_seed"),
                rs.getString("founder_role"), rs.getString("founder_description"), rs.getString("founder_profile_url"),
                rs.getString("founder_email"), rs.getString("email_source"), rs.getString("email_status"),
                rs.getString("contact_research_status"), rs.getObject("email_verified_at", java.time.OffsetDateTime.class), rs.getObject("founder_verified_at", java.time.OffsetDateTime.class),
                rs.getObject("saved_at", java.time.OffsetDateTime.class),
                rs.getString("company_entity_id"), rs.getString("founder_entity_id"),
                List.of(), List.of(), List.of(), List.of(), rs.getBoolean("saved_by_current_user"));
    }

    private static String selectSql() {
        return """
                SELECT EXISTS (
                           SELECT 1 FROM user_saved_founder usf
                           WHERE usf.user_id = ? AND usf.founder_id = f.id
                       ) saved_by_current_user,
                       s.id startup_id, f.id founder_id, s.name company_name, s.website_url, s.domain company_domain,
                       s.industry, s.location,
                       s.description company_description, f.record_status founder_status, s.record_status company_status,
                       CASE WHEN f.identity_status IN ('NEEDS_REVIEW', 'UNRESOLVED', 'NON_PERSON')
                            THEN 'Founder information unavailable' ELSE f.full_name END founder_name,
                       f.identity_status, f.source_review_status,
                       (s.seed_record_id IS NOT NULL) curated_seed,
                       CASE WHEN f.identity_status IN ('NEEDS_REVIEW', 'UNRESOLVED', 'NON_PERSON')
                            THEN NULL ELSE f.role END founder_role,
                       CASE WHEN f.identity_status IN ('NEEDS_REVIEW', 'UNRESOLVED', 'NON_PERSON')
                            THEN NULL ELSE f.public_description END founder_description,
                       CASE WHEN f.identity_status IN ('NEEDS_REVIEW', 'UNRESOLVED', 'NON_PERSON')
                            THEN NULL ELSE f.public_profile_url END founder_profile_url,
                       CASE WHEN f.identity_status IN ('NEEDS_REVIEW', 'UNRESOLVED', 'NON_PERSON')
                            THEN NULL ELSE f.email END founder_email,
                       CASE WHEN f.identity_status IN ('NEEDS_REVIEW', 'UNRESOLVED', 'NON_PERSON')
                            THEN NULL ELSE f.email_source END email_source,
                       CASE WHEN f.identity_status IN ('NEEDS_REVIEW', 'UNRESOLVED', 'NON_PERSON')
                            THEN 'NOT_RESEARCHED' ELSE f.email_status END email_status,
                       CASE WHEN f.identity_status IN ('NEEDS_REVIEW', 'UNRESOLVED', 'NON_PERSON')
                            THEN 'NOT_RESEARCHED' ELSE f.contact_research_status END contact_research_status,
                       f.email_verified_at, f.verified_at founder_verified_at,
                       s.created_at saved_at,
                       s.wikidata_entity_id company_entity_id, f.wikidata_entity_id founder_entity_id
                FROM startup s JOIN founder f ON f.startup_id = s.id
                """;
    }

    private static boolean isHttpUrl(String value) {
        try {
            URI uri = URI.create(value);
            return ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    && uri.getHost() != null && uri.getUserInfo() == null;
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }

    private static String blankToNull(String value) { return value == null || value.isBlank() ? null : value.trim(); }

    private static boolean isUnresolvedIdentity(String identityStatus) {
        return "NEEDS_REVIEW".equalsIgnoreCase(identityStatus)
                || "UNRESOLVED".equalsIgnoreCase(identityStatus)
                || "NON_PERSON".equalsIgnoreCase(identityStatus);
    }
}
