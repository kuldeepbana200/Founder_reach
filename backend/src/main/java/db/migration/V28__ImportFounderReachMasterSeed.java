package db.migration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class V28__ImportFounderReachMasterSeed extends BaseJavaMigration {
    private static final Logger logger = LoggerFactory.getLogger(V28__ImportFounderReachMasterSeed.class);
    private static final String SEED_RESOURCE = "/db/seed/founderreach_master_seed_v1.json";
    private static final String EXPECTED_VERSION = "1.0.0";
    private static final String PUBLIC_SOURCE_UNVERIFIED = "PUBLIC_SOURCE_UNVERIFIED";

    @Override
    public void migrate(Context context) throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        JsonNode dataset = readDataset(mapper);
        validateDataset(dataset);

        Connection connection = context.getConnection();
        ImportCounts counts = new ImportCounts();
        Map<String, JsonNode> foundersById = indexBy(dataset.path("founders"), "founder_id");
        Map<String, UUID> startupIds = new HashMap<>();
        Map<String, UUID> founderIds = new HashMap<>();

        for (JsonNode company : dataset.path("companies")) {
            CompanyResolution resolution = resolveCompany(connection, company);
            if (resolution.skipReason() != null) {
                counts.companiesSkipped++;
                logger.warn("V28 skipped company {} ({}): {}", text(company, "company_id"),
                        text(company, "company_name"), resolution.skipReason());
                continue;
            }
            startupIds.put(requiredText(company, "company_id"), resolution.id());
            if (resolution.inserted()) counts.companiesInserted++;
            else counts.companiesReused++;
            fillMissingCompanyFields(connection, resolution.id(), company);
            addCompanyAliases(connection, resolution.id(), company);
            counts.companySourcesInserted += addCompanySources(connection, resolution.id(), company);
        }

        Map<String, JsonNode> founderContacts = new HashMap<>();
        for (JsonNode contact : dataset.path("founder_contacts")) {
            founderContacts.put(requiredText(contact, "founder_id"), contact);
        }

        for (JsonNode founder : dataset.path("founders")) {
            String companyId = requiredText(founder, "company_id");
            UUID startupId = startupIds.get(companyId);
            if (startupId == null) {
                counts.foundersSkipped++;
                continue;
            }
            FounderResolution resolution = resolveFounder(connection, startupId, founder,
                    founderContacts.get(requiredText(founder, "founder_id")));
            if (resolution.skipReason() != null) {
                counts.foundersSkipped++;
                logger.warn("V28 skipped founder {} ({}) at {}: {}",
                        text(founder, "founder_id"), text(founder, "founder_name"),
                        text(founder, "company_name"), resolution.skipReason());
                continue;
            }
            founderIds.put(requiredText(founder, "founder_id"), resolution.id());
            if (resolution.inserted()) counts.foundersInserted++;
            else counts.foundersReused++;

            fillMissingFounderFields(connection, resolution.id(), startupId, founder);
            counts.identitySourcesInserted += addIdentitySources(connection, resolution.id(), founder);
            counts.profileFactsInserted += addProfileFacts(connection, startupId, resolution.id(), founder);
        }

        for (JsonNode evidence : dataset.path("evidence")) {
            UUID founderId = founderIds.get(text(evidence, "founder_id"));
            if (founderId == null) {
                counts.evidenceSkipped++;
                continue;
            }
            JsonNode source = findSource(dataset.path("source_registry"), text(evidence, "source_id"));
            counts.evidenceInserted += addSource(connection, null, founderId,
                    "master_evidence_" + fieldToken(requiredText(evidence, "evidence_id")),
                    requiredText(evidence, "source_url"),
                    evidenceNote(mapper, evidence, source, foundersById.get(text(evidence, "founder_id"))));
        }

        for (JsonNode contact : dataset.path("founder_contacts")) {
            UUID founderId = founderIds.get(text(contact, "founder_id"));
            if (founderId == null) {
                counts.contactsSkipped++;
                continue;
            }
            counts.founderContactsInserted += addContact(connection, founderId, null, contact,
                    "FOUNDER", contactNote(mapper, contact));
            counts.contactSourcesInserted += addSource(connection, null, founderId,
                    "master_founder_contact_" + fieldToken(requiredText(contact, "contact_id")),
                    requiredText(contact, "source_url"), contactNote(mapper, contact));
            fillPrimaryFounderEmailIfBlank(connection, founderId, contact);
        }

        for (JsonNode contact : dataset.path("company_contacts")) {
            UUID startupId = startupIds.get(text(contact, "company_id"));
            if (startupId == null) {
                counts.contactsSkipped++;
                continue;
            }
            counts.companyContactsInserted += addContact(connection, null, startupId, contact,
                    "COMPANY", contactNote(mapper, contact));
            counts.contactSourcesInserted += addSource(connection, startupId, null,
                    "master_company_contact_" + fieldToken(requiredText(contact, "company_contact_id")),
                    requiredText(contact, "source_url"), contactNote(mapper, contact));
        }

        counts.registrySourcesInserted += addRegistrySources(
                connection, mapper, dataset, startupIds, founderIds);

        logger.info("V28 master seed import complete: companies inserted={}, reused={}, skipped={}; "
                        + "founders inserted={}, reused={}, skipped={}; founder contacts inserted={}, "
                        + "company contacts inserted={}, evidence sources inserted={}, profile facts inserted={}, "
                        + "identity sources inserted={}, company sources inserted={}, registry sources inserted={}, "
                        + "contact sources inserted={}, evidence skipped={}, contacts skipped={}",
                counts.companiesInserted, counts.companiesReused, counts.companiesSkipped,
                counts.foundersInserted, counts.foundersReused, counts.foundersSkipped,
                counts.founderContactsInserted, counts.companyContactsInserted, counts.evidenceInserted,
                counts.profileFactsInserted, counts.identitySourcesInserted, counts.companySourcesInserted,
                counts.registrySourcesInserted, counts.contactSourcesInserted,
                counts.evidenceSkipped, counts.contactsSkipped);
    }

    private static JsonNode readDataset(ObjectMapper mapper) throws Exception {
        try (InputStream input = V28__ImportFounderReachMasterSeed.class
                .getResourceAsStream(SEED_RESOURCE)) {
            if (input == null) {
                throw new IllegalStateException("Master founder seed resource is missing: " + SEED_RESOURCE);
            }
            return mapper.readTree(input);
        }
    }

    private static void validateDataset(JsonNode dataset) {
        if (!EXPECTED_VERSION.equals(text(dataset, "version"))) {
            throw new IllegalStateException("V28 requires master seed version " + EXPECTED_VERSION + ".");
        }
        requireArray(dataset, "companies");
        requireArray(dataset, "founders");
        requireArray(dataset, "founder_contacts");
        requireArray(dataset, "company_contacts");
        requireArray(dataset, "evidence");
        requireArray(dataset, "source_registry");
        requireArray(dataset, "identity_only_candidates");
        requireArray(dataset, "unresolved_fact_review");
        requireArray(dataset, "seed_only_company_review");
        requireArray(dataset, "profile_claim_review");
        requireArray(dataset, "email_contact_review");

        Set<String> companyIds = new HashSet<>();
        Set<String> domains = new HashSet<>();
        for (JsonNode company : dataset.path("companies")) {
            String companyId = requiredText(company, "company_id");
            String domain = normalizedDomain(requiredText(company, "domain"));
            requiredText(company, "company_name");
            requireHttpUrl(requiredText(company, "website"), "company website");
            if (!companyId.matches("FRC-C\\d{4}") || !companyIds.add(companyId)
                    || !domains.add(domain)) {
                throw new IllegalStateException("V28 found a duplicate or invalid company identity: " + companyId);
            }
        }

        Set<String> founderIds = new HashSet<>();
        Set<String> relationshipKeys = new HashSet<>();
        for (JsonNode founder : dataset.path("founders")) {
            String founderId = requiredText(founder, "founder_id");
            String companyId = requiredText(founder, "company_id");
            String domain = normalizedDomain(requiredText(founder, "company_domain"));
            String name = requiredText(founder, "founder_name");
            if (!founderId.matches("FRC-F\\d{4}") || !founderIds.add(founderId)
                    || !companyIds.contains(companyId)
                    || !relationshipKeys.add(domain + ":" + normalize(name))) {
                throw new IllegalStateException("V28 found a duplicate or invalid founder identity: " + founderId);
            }
            if (!PUBLIC_SOURCE_UNVERIFIED.equals(text(founder, "database_identity_status"))
                    || !founder.path("send_allowed_for_assignment").isBoolean()
                    || founder.path("send_allowed_for_assignment").asBoolean()) {
                throw new IllegalStateException("V28 requires public-source-unverified, non-sendable founder "
                        + founderId + ".");
            }
            if (!domain.equals(normalizedDomain(requiredText(
                    companyById(dataset.path("companies"), companyId), "domain")))) {
                throw new IllegalStateException("Founder company domain does not match company " + companyId + ".");
            }
            validateUrlArray(founder.path("identity_source_urls"), "identity_source_urls");
            validateUrlArray(founder.path("profile_facts"), "profile_facts", "source_url");
        }

        Set<String> contactIds = new HashSet<>();
        Map<String, String> founderCompanyIds = new HashMap<>();
        for (JsonNode founder : dataset.path("founders")) {
            founderCompanyIds.put(requiredText(founder, "founder_id"),
                    requiredText(founder, "company_id"));
        }
        for (JsonNode contact : dataset.path("founder_contacts")) {
            String id = requiredText(contact, "contact_id");
            if (!id.matches("FRC-CT\\d{4}") || !contactIds.add(id)
                    || !founderIds.contains(requiredText(contact, "founder_id"))
                    || !companyIds.contains(requiredText(contact, "company_id"))
                    || !requiredText(contact, "company_id").equals(
                            founderCompanyIds.get(requiredText(contact, "founder_id")))) {
                throw new IllegalStateException("V28 found an invalid founder contact: " + id);
            }
            validateContact(contact, "email_address", "source_url", "deliverability_status");
            if (!"NOT_TESTED".equals(text(contact, "deliverability_status"))
                    || contact.path("send_allowed_for_assignment").asBoolean(true)) {
                throw new IllegalStateException("V28 founder contacts must remain unverified and non-sendable.");
            }
        }

        Set<String> companyContactIds = new HashSet<>();
        for (JsonNode contact : dataset.path("company_contacts")) {
            String id = requiredText(contact, "company_contact_id");
            if (!id.matches("FRC-CCT\\d{3}") || !companyContactIds.add(id)
                    || !companyIds.contains(requiredText(contact, "company_id"))) {
                throw new IllegalStateException("V28 found an invalid company contact: " + id);
            }
            validateContact(contact, "email_address", "source_url", "deliverability_status");
            if (!"COMPANY_INBOX_NOT_FOUNDER_EMAIL".equals(text(contact, "contact_type"))
                    || !"NOT_TESTED".equals(text(contact, "deliverability_status"))
                    || contact.path("send_allowed_for_assignment").asBoolean(true)) {
                throw new IllegalStateException("V28 company contacts must remain separate and unverified.");
            }
        }

        Set<String> evidenceIds = new HashSet<>();
        for (JsonNode evidence : dataset.path("evidence")) {
            String id = requiredText(evidence, "evidence_id");
            if (!id.matches("FRE-\\d{5}") || !evidenceIds.add(id)
                    || !founderIds.contains(requiredText(evidence, "founder_id"))) {
                throw new IllegalStateException("V28 found an invalid evidence identity: " + id);
            }
            requireHttpUrl(requiredText(evidence, "source_url"), "evidence source");
        }

        Set<String> sourceIds = new HashSet<>();
        for (JsonNode source : dataset.path("source_registry")) {
            String id = requiredText(source, "source_id");
            if (!sourceIds.add(id)) {
                throw new IllegalStateException("V28 found a duplicate namespaced source ID: " + id);
            }
            requireHttpUrl(requiredText(source, "url"), "source registry");
        }
    }

    private static void validateContact(JsonNode contact, String emailField, String urlField,
                                        String deliverabilityField) {
        String email = requiredText(contact, emailField);
        if (email.length() > 320 || !email.contains("@")) {
            throw new IllegalStateException("V28 found an invalid contact address.");
        }
        requireHttpUrl(requiredText(contact, urlField), "contact source");
        requiredText(contact, deliverabilityField);
    }

    private static CompanyResolution resolveCompany(Connection connection, JsonNode company)
            throws SQLException {
        String name = requiredText(company, "company_name");
        String domain = normalizedDomain(requiredText(company, "domain"));
        List<StartupMatch> matches = findStartupMatches(connection, domain);
        if (matches.stream().anyMatch(match -> match.ownerUserId() != null)) {
            return CompanyResolution.skipped("a matching company is user-owned");
        }
        if (matches.size() > 1) {
            return CompanyResolution.skipped("multiple shared companies match the normalized domain");
        }
        if (matches.size() == 1) return CompanyResolution.found(matches.get(0).id(), false);

        String website = requiredText(company, "website");
        String sector = joinedArray(company.path("sector_labels"), ", ");
        String location = firstArrayValue(company.path("locations"));
        String stage = text(company, "funding_stage");
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO startup(name, website_url, domain, industry, location, stage, description,
                                    record_status, normalized_name, owner_user_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, 'CANDIDATE', ?, NULL)
                ON CONFLICT DO NOTHING
                RETURNING id
                """)) {
            statement.setString(1, name);
            statement.setString(2, website);
            statement.setString(3, domain);
            statement.setString(4, bounded(sector, 160));
            statement.setString(5, bounded(location, 160));
            statement.setString(6, bounded(stage, 100));
            statement.setString(7, text(company, "description"));
            statement.setString(8, bounded(normalize(name), 240));
            try (ResultSet result = statement.executeQuery()) {
                if (result.next()) return CompanyResolution.found(result.getObject(1, UUID.class), true);
            }
        }

        List<StartupMatch> racedMatches = findStartupMatches(connection, domain);
        if (racedMatches.size() == 1 && racedMatches.get(0).ownerUserId() == null) {
            return CompanyResolution.found(racedMatches.get(0).id(), false);
        }
        if (racedMatches.stream().anyMatch(match -> match.ownerUserId() != null)) {
            return CompanyResolution.skipped("a concurrent insert resolved to a user-owned company");
        }
        throw new SQLException("Could not insert or safely resolve company " + domain
                + "; a normalized-name conflict may require manual review.");
    }

    private static List<StartupMatch> findStartupMatches(Connection connection, String domain)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT s.id, s.owner_user_id
                FROM startup s
                WHERE (s.domain IS NOT NULL AND lower(regexp_replace(
                           regexp_replace(btrim(s.domain), '^www[.]', '', 'i'), '[.]$', '')) = ?)
                   OR (s.website_url IS NOT NULL AND lower(regexp_replace(
                           split_part(regexp_replace(btrim(s.website_url), '^https?://', '', 'i'), '/', 1),
                           '^www[.]', '', 'i')) = ?)
                """)) {
            statement.setString(1, domain);
            statement.setString(2, domain);
            try (ResultSet result = statement.executeQuery()) {
                List<StartupMatch> matches = new ArrayList<>();
                while (result.next()) {
                    matches.add(new StartupMatch(result.getObject("id", UUID.class),
                            result.getObject("owner_user_id", UUID.class)));
                }
                return matches;
            }
        }
    }

    private static void fillMissingCompanyFields(Connection connection, UUID startupId, JsonNode company)
            throws SQLException {
        String name = requiredText(company, "company_name");
        try (PreparedStatement statement = connection.prepareStatement("""
                UPDATE startup
                SET domain = COALESCE(NULLIF(btrim(domain), ''), ?),
                    website_url = COALESCE(NULLIF(btrim(website_url), ''), ?),
                    industry = COALESCE(NULLIF(btrim(industry), ''), ?),
                    location = COALESCE(NULLIF(btrim(location), ''), ?),
                    stage = COALESCE(NULLIF(btrim(stage), ''), ?),
                    description = COALESCE(NULLIF(btrim(description), ''), ?),
                    normalized_name = COALESCE(NULLIF(btrim(normalized_name), ''), ?),
                    updated_at = now()
                WHERE id = ? AND owner_user_id IS NULL
                  AND (NULLIF(btrim(domain), '') IS NULL
                       OR NULLIF(btrim(website_url), '') IS NULL
                       OR (NULLIF(btrim(industry), '') IS NULL AND ? IS NOT NULL)
                       OR (NULLIF(btrim(location), '') IS NULL AND ? IS NOT NULL)
                       OR (NULLIF(btrim(stage), '') IS NULL AND ? IS NOT NULL)
                       OR (NULLIF(btrim(description), '') IS NULL AND ? IS NOT NULL)
                       OR NULLIF(btrim(normalized_name), '') IS NULL)
                """)) {
            statement.setString(1, normalizedDomain(requiredText(company, "domain")));
            statement.setString(2, requiredText(company, "website"));
            statement.setString(3, bounded(joinedArray(company.path("sector_labels"), ", "), 160));
            statement.setString(4, bounded(firstArrayValue(company.path("locations")), 160));
            statement.setString(5, bounded(text(company, "funding_stage"), 100));
            statement.setString(6, text(company, "description"));
            statement.setString(7, bounded(normalize(name), 240));
            statement.setObject(8, startupId);
            statement.setString(9, bounded(joinedArray(company.path("sector_labels"), ", "), 160));
            statement.setString(10, bounded(firstArrayValue(company.path("locations")), 160));
            statement.setString(11, bounded(text(company, "funding_stage"), 100));
            statement.setString(12, text(company, "description"));
            statement.executeUpdate();
        }
    }

    private static void addCompanyAliases(Connection connection, UUID startupId, JsonNode company)
            throws SQLException {
        addAlias(connection, startupId, text(company, "company_name"), text(company, "website"));
        for (JsonNode alias : company.path("name_aliases")) {
            addAlias(connection, startupId, alias.asText(), firstCompanySource(company));
        }
        for (JsonNode alias : company.path("website_aliases")) {
            addAlias(connection, startupId, alias.asText(), alias.asText());
        }
    }

    private static void addAlias(Connection connection, UUID startupId, String alias, String sourceUrl)
            throws SQLException {
        if (alias == null || alias.isBlank() || alias.length() > 240) return;
        String normalizedAlias = bounded(normalize(alias), 240);
        if (normalizedAlias == null) return;
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO company_alias(startup_id, alias, normalized_alias, source_url)
                VALUES (?, ?, ?, ?)
                ON CONFLICT (startup_id, normalized_alias) DO NOTHING
                """)) {
            statement.setObject(1, startupId);
            statement.setString(2, alias);
            statement.setString(3, normalizedAlias);
            statement.setString(4, sourceUrl);
            statement.executeUpdate();
        }
    }

    private static int addCompanySources(Connection connection, UUID startupId, JsonNode company)
            throws SQLException {
        int inserted = 0;
        Set<String> urls = new LinkedHashSet<>();
        for (JsonNode url : company.path("company_source_urls")) {
            if (url.isTextual() && !url.asText().isBlank()) urls.add(url.asText());
        }
        String note = company.toString();
        for (String url : urls) {
            inserted += addSource(connection, startupId, null,
                    "master_company_" + shortHash(url), url, note);
        }
        if (urls.isEmpty()) {
            inserted += addSource(connection, startupId, null,
                    "master_company_metadata_" + fieldToken(requiredText(company, "company_id")),
                    requiredText(company, "website"), note);
        }
        return inserted;
    }

    private static FounderResolution resolveFounder(Connection connection, UUID startupId,
                                                     JsonNode founder, JsonNode contact)
            throws SQLException {
        String name = requiredText(founder, "founder_name");
        String normalizedName = normalize(name);
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT f.id, f.identity_status
                FROM founder f
                WHERE f.startup_id = ?
                  AND btrim(lower(regexp_replace(btrim(f.full_name), '[^a-zA-Z0-9]+', ' ', 'g'))) = ?
                """)) {
            statement.setObject(1, startupId);
            statement.setString(2, normalizedName);
            try (ResultSet result = statement.executeQuery()) {
                List<FounderMatch> matches = new ArrayList<>();
                while (result.next()) {
                    matches.add(new FounderMatch(result.getObject(1, UUID.class), result.getString(2)));
                }
                if (matches.size() > 1) {
                    return FounderResolution.skipped(
                            "multiple founder records match the normalized name and company domain");
                }
                if (matches.size() == 1) {
                    FounderMatch match = matches.get(0);
                    String identityStatus = match.identityStatus();
                    if ("UNRESOLVED".equals(identityStatus) || "NON_PERSON".equals(identityStatus)) {
                        return FounderResolution.skipped("the existing founder identity is marked "
                                + identityStatus + " and requires review");
                    }
                    return FounderResolution.found(match.id(), false);
                }
            }
        }

        String email = usablePrimaryEmail(contact) ? text(contact, "email_address") : null;
        String contactStatus = email == null ? "NOT_RESEARCHED" : "FOUND_UNVERIFIED";
        String relationshipId = "MASTER_V1:" + shortHash(
                normalizedDomain(requiredText(founder, "company_domain")) + ":" + normalizedName);
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO founder(startup_id, full_name, role, email, email_source, email_status,
                                    contact_research_status, identity_status, record_status,
                                    seed_relationship_id, source_review_status, curated_discoverable)
                VALUES (?, ?, ?, ?, ?, ?, ?, 'PUBLIC_SOURCE_UNVERIFIED', 'CANDIDATE', ?, ?, ?)
                ON CONFLICT DO NOTHING
                RETURNING id
                """)) {
            statement.setObject(1, startupId);
            statement.setString(2, name);
            statement.setString(3, bounded(text(founder, "founder_role"), 160));
            statement.setString(4, email);
            statement.setString(5, email == null ? null : text(contact, "source_url"));
            statement.setString(6, contactStatus);
            statement.setString(7, contactStatus);
            statement.setString(8, relationshipId);
            statement.setString(9, bounded(text(founder, "source_review_status"), 64));
            statement.setBoolean(10, founder.path("discovery_eligible").asBoolean(false));
            try (ResultSet result = statement.executeQuery()) {
                if (result.next()) return FounderResolution.found(result.getObject(1, UUID.class), true);
            }
        }

        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT id
                FROM founder
                WHERE startup_id = ?
                  AND btrim(lower(regexp_replace(btrim(full_name), '[^a-zA-Z0-9]+', ' ', 'g'))) = ?
                """)) {
            statement.setObject(1, startupId);
            statement.setString(2, normalizedName);
            try (ResultSet result = statement.executeQuery()) {
                if (result.next()) return FounderResolution.found(result.getObject(1, UUID.class), false);
            }
        }
        throw new SQLException("Could not insert or safely resolve founder "
                + text(founder, "founder_id") + " at " + text(founder, "company_name"));
    }

    private static void fillMissingFounderFields(Connection connection, UUID founderId,
                                                 UUID startupId, JsonNode founder) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                UPDATE founder f
                SET role = COALESCE(NULLIF(btrim(f.role), ''), ?),
                    source_review_status = COALESCE(NULLIF(btrim(f.source_review_status), ''), ?),
                    identity_status = CASE
                        WHEN f.identity_status IN ('MANUAL_UNREVIEWED', 'NEEDS_REVIEW')
                            THEN 'PUBLIC_SOURCE_UNVERIFIED'
                        ELSE f.identity_status
                    END,
                    curated_discoverable = ?,
                    updated_at = now()
                WHERE f.id = ? AND f.startup_id = ?
                  AND EXISTS (SELECT 1 FROM startup s
                              WHERE s.id = f.startup_id AND s.owner_user_id IS NULL)
                  AND ( (NULLIF(btrim(f.role), '') IS NULL AND ? IS NOT NULL)
                     OR (NULLIF(btrim(f.source_review_status), '') IS NULL AND ? IS NOT NULL)
                     OR f.identity_status IN ('MANUAL_UNREVIEWED', 'NEEDS_REVIEW')
                     OR f.curated_discoverable IS DISTINCT FROM ? )
                """)) {
            statement.setString(1, bounded(text(founder, "founder_role"), 160));
            statement.setString(2, bounded(text(founder, "source_review_status"), 64));
            statement.setBoolean(3, founder.path("discovery_eligible").asBoolean(false));
            statement.setObject(4, founderId);
            statement.setObject(5, startupId);
            statement.setString(6, bounded(text(founder, "founder_role"), 160));
            statement.setString(7, bounded(text(founder, "source_review_status"), 64));
            statement.setBoolean(8, founder.path("discovery_eligible").asBoolean(false));
            statement.executeUpdate();
        }
    }

    private static int addIdentitySources(Connection connection, UUID founderId, JsonNode founder)
            throws SQLException {
        int inserted = 0;
        Set<String> urls = new LinkedHashSet<>();
        for (JsonNode url : founder.path("identity_source_urls")) {
            if (url.isTextual() && !url.asText().isBlank()) urls.add(url.asText());
        }
        for (String url : urls) {
            inserted += addSource(connection, null, founderId,
                    "master_identity_" + shortHash(url), url, founder.toString());
        }
        return inserted;
    }

    private static int addProfileFacts(Connection connection, UUID startupId, UUID founderId,
                                       JsonNode founder) throws SQLException {
        int inserted = 0;
        int index = 0;
        for (JsonNode fact : founder.path("profile_facts")) {
            String sourceUrl = text(fact, "source_url");
            if (sourceUrl == null || sourceUrl.isBlank()) continue;
            String factType = normalizeField(text(fact, "fact_type"));
            String fieldName = "master_fact_" + fieldToken(requiredText(founder, "founder_id"))
                    + "_" + index++ + "_" + factType;
            boolean companyFact = "company_product".equals(text(fact, "fact_type"));
            inserted += addSource(connection, companyFact ? startupId : null,
                    companyFact ? null : founderId, fieldName, sourceUrl, fact.toString());
        }
        return inserted;
    }

    private static int addContact(Connection connection, UUID founderId, UUID startupId,
                                  JsonNode contact, String ownerType, String evidence) throws SQLException {
        String email = requiredText(contact, "email_address");
        String contactType = "COMPANY".equals(ownerType)
                ? "COMPANY_INBOX_NOT_FOUNDER_EMAIL"
                : ("THIRD_PARTY_COMPANY_DIRECTORY".equals(text(contact, "source_type"))
                    ? "FOUNDER_DIRECTORY_LEAD" : "FOUNDER_PROFESSIONAL_EMAIL");
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO contact_record(founder_id, startup_id, email, owner_type, contact_type,
                                           discovery_source, source_url, source_title,
                                           verification_status, evidence, confidence)
                VALUES (?, ?, ?, ?, ?, 'MASTER_SEED', ?, ?, 'FOUND_UNVERIFIED', ?, NULL)
                ON CONFLICT DO NOTHING
                """)) {
            statement.setObject(1, founderId);
            statement.setObject(2, startupId);
            statement.setString(3, email);
            statement.setString(4, ownerType);
            statement.setString(5, contactType);
            statement.setString(6, text(contact, "source_url"));
            statement.setString(7, text(contact, "source_title"));
            statement.setString(8, evidence);
            return statement.executeUpdate();
        }
    }

    private static void fillPrimaryFounderEmailIfBlank(Connection connection, UUID founderId,
                                                       JsonNode contact) throws SQLException {
        if (!usablePrimaryEmail(contact)) return;
        try (PreparedStatement statement = connection.prepareStatement("""
                UPDATE founder f
                SET email = ?, email_source = COALESCE(NULLIF(btrim(f.email_source), ''), ?),
                    email_status = 'FOUND_UNVERIFIED',
                    contact_research_status = 'FOUND_UNVERIFIED', updated_at = now()
                WHERE f.id = ? AND (f.email IS NULL OR btrim(f.email) = '')
                  AND upper(f.email_status) IN ('NOT_FOUND', 'NOT_RESEARCHED',
                                                'FOUND_UNVERIFIED', 'DOMAIN_CHECKED')
                  AND f.contact_research_status IN ('NOT_FOUND', 'NOT_RESEARCHED',
                                                    'FOUND_UNVERIFIED')
                  AND EXISTS (SELECT 1 FROM startup s
                              WHERE s.id = f.startup_id AND s.owner_user_id IS NULL)
                """)) {
            statement.setString(1, text(contact, "email_address"));
            statement.setString(2, text(contact, "source_url"));
            statement.setObject(3, founderId);
            statement.executeUpdate();
        }
    }

    private static boolean usablePrimaryEmail(JsonNode contact) {
        String publicationStatus = contact == null ? null : text(contact, "publication_status");
        return publicationStatus != null && publicationStatus.startsWith("PUBLICLY_PUBLISHED")
                && !"THIRD_PARTY_COMPANY_DIRECTORY".equals(text(contact, "source_type"));
    }

    private static int addSource(Connection connection, UUID startupId, UUID founderId,
                                 String fieldName, String sourceUrl, String evidence) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO source_record(startup_id, founder_id, field_name, source_url,
                                          source_kind, evidence_note)
                VALUES (?, ?, ?, ?, 'CURATED_SEED', ?)
                ON CONFLICT DO NOTHING
                """)) {
            statement.setObject(1, startupId);
            statement.setObject(2, founderId);
            statement.setString(3, bounded(fieldName, 100));
            statement.setString(4, sourceUrl);
            statement.setString(5, evidence);
            return statement.executeUpdate();
        }
    }

    private static int addRegistrySources(Connection connection, ObjectMapper mapper, JsonNode dataset,
                                          Map<String, UUID> startupIds, Map<String, UUID> founderIds)
            throws Exception {
        Map<String, Set<String>> companyIdsByUrl = new HashMap<>();
        for (JsonNode company : dataset.path("companies")) {
            for (JsonNode url : company.path("company_source_urls")) {
                if (url.isTextual()) {
                    companyIdsByUrl.computeIfAbsent(url.asText(), ignored -> new LinkedHashSet<>())
                            .add(requiredText(company, "company_id"));
                }
            }
        }
        Map<String, Set<String>> founderIdsBySource = new HashMap<>();
        for (JsonNode evidence : dataset.path("evidence")) {
            String sourceId = text(evidence, "source_id");
            if (sourceId != null) {
                founderIdsBySource.computeIfAbsent(sourceId, ignored -> new LinkedHashSet<>())
                        .add(requiredText(evidence, "founder_id"));
            }
        }

        int inserted = 0;
        for (JsonNode source : dataset.path("source_registry")) {
            String sourceId = requiredText(source, "source_id");
            Set<String> relatedCompanies = companyIdsByUrl.getOrDefault(
                    requiredText(source, "url"), Set.of());
            for (String companyId : relatedCompanies) {
                UUID startupId = startupIds.get(companyId);
                if (startupId != null) {
                    inserted += addSource(connection, startupId, null,
                            "master_registry_" + fieldToken(sourceId), requiredText(source, "url"),
                            mapper.writeValueAsString(source));
                }
            }
            for (String founderId : founderIdsBySource.getOrDefault(sourceId, Set.of())) {
                UUID databaseFounderId = founderIds.get(founderId);
                if (databaseFounderId != null) {
                    inserted += addSource(connection, null, databaseFounderId,
                            "master_registry_" + fieldToken(sourceId), requiredText(source, "url"),
                            mapper.writeValueAsString(source));
                }
            }
            if (relatedCompanies.isEmpty()
                    && founderIdsBySource.getOrDefault(sourceId, Set.of()).isEmpty()) {
                logger.warn("V28 retained source registry record {} only in the packaged master dataset; "
                        + "it has no imported company or founder relationship.", sourceId);
            }
        }
        return inserted;
    }

    private static JsonNode findSource(JsonNode sources, String sourceId) {
        if (sourceId == null) return null;
        for (JsonNode source : sources) {
            if (sourceId.equals(text(source, "source_id"))) return source;
        }
        return null;
    }

    private static String evidenceNote(ObjectMapper mapper, JsonNode evidence, JsonNode source,
                                       JsonNode founder)
            throws Exception {
        return mapper.createObjectNode()
                .put("canonical_founder_id", text(evidence, "founder_id"))
                .put("canonical_company_id", text(founder, "company_id"))
                .put("founder_source_ids", founder == null ? null : founder.path("source_ids").toString())
                .put("identity_review_status", text(founder, "source_identity_review_status"))
                .put("profile_review_status", text(founder, "source_review_status"))
                .put("evidence_id", text(evidence, "evidence_id"))
                .put("fact_type", text(evidence, "fact_type"))
                .put("fact_value", text(evidence, "fact_value"))
                .put("source_id", text(evidence, "source_id"))
                .put("source_registry", source == null ? null : source.toString())
                .put("source_publisher", text(evidence, "source_publisher"))
                .put("source_type", text(evidence, "source_type"))
                .put("source_title", text(evidence, "source_title"))
                .put("supporting_excerpt", text(evidence, "supporting_excerpt"))
                .put("verification_status", text(evidence, "verification_status"))
                .put("accessed_date", text(evidence, "accessed_date"))
                .put("review_notes", text(evidence, "review_notes"))
                .toString();
    }

    private static String contactNote(ObjectMapper mapper, JsonNode contact) throws Exception {
        return mapper.writeValueAsString(contact);
    }

    private static JsonNode companyById(JsonNode companies, String companyId) {
        for (JsonNode company : companies) {
            if (companyId.equals(text(company, "company_id"))) return company;
        }
        throw new IllegalStateException("V28 founder references unknown company " + companyId + ".");
    }

    private static Map<String, JsonNode> indexBy(JsonNode array, String field) {
        Map<String, JsonNode> result = new HashMap<>();
        for (JsonNode node : array) result.put(text(node, field), node);
        return result;
    }

    private static void requireArray(JsonNode dataset, String field) {
        if (!dataset.path(field).isArray()) {
            throw new IllegalStateException("V28 master seed field " + field + " is not an array.");
        }
    }

    private static void validateUrlArray(JsonNode array, String field) {
        if (!array.isArray()) {
            throw new IllegalStateException("V28 master seed field " + field + " is not an array.");
        }
        for (JsonNode value : array) {
            if (!value.isObject()) {
                requireHttpUrl(value.asText(), field);
            } else if (value.has("source_url")) {
                requireHttpUrl(requiredText(value, "source_url"), field);
            }
        }
    }

    private static void validateUrlArray(JsonNode array, String field, String urlField) {
        if (!array.isArray()) {
            throw new IllegalStateException("V28 master seed field " + field + " is not an array.");
        }
        for (JsonNode value : array) requireHttpUrl(requiredText(value, urlField), field);
    }

    private static void requireHttpUrl(String value, String field) {
        try {
            URI uri = URI.create(value);
            if (!("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    || uri.getHost() == null) throw new IllegalArgumentException();
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException("V28 found an invalid HTTP URL in " + field + ": " + value, ex);
        }
    }

    private static String normalizedDomain(String value) {
        String domain = value.trim().toLowerCase(Locale.ROOT);
        if (domain.startsWith("www.")) domain = domain.substring(4);
        if (domain.endsWith(".")) domain = domain.substring(0, domain.length() - 1);
        if (!domain.matches("(?=.{1,253}$)(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z]{2,63}")) {
            throw new IllegalStateException("V28 found an invalid company domain: " + value);
        }
        return domain;
    }

    private static String normalize(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", " ").trim().replaceAll("\\s+", " ");
    }

    private static String normalizeField(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "_").replaceAll("^_+|_+$", "");
    }

    private static String shortHash(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder();
            for (int index = 0; index < 8; index++) {
                result.append(String.format(Locale.ROOT, "%02x", digest[index] & 0xff));
            }
            return result.toString();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("Could not create a deterministic master seed key.", ex);
        }
    }

    private static String fieldToken(String value) {
        return normalizeField(value).replaceAll("_", "");
    }

    private static String joinedArray(JsonNode array, String separator) {
        List<String> values = new ArrayList<>();
        for (JsonNode value : array) {
            if (value.isTextual() && !value.asText().isBlank()) values.add(value.asText().trim());
        }
        return values.isEmpty() ? null : String.join(separator, values);
    }

    private static String firstArrayValue(JsonNode array) {
        for (JsonNode value : array) {
            if (value.isTextual() && !value.asText().isBlank()) return value.asText().trim();
        }
        return null;
    }

    private static String firstCompanySource(JsonNode company) {
        return firstArrayValue(company.path("company_source_urls"));
    }

    private static String bounded(String value, int maxLength) {
        return value == null || value.isBlank() || value.length() > maxLength ? null : value;
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() || !value.isValueNode() ? null : value.asText();
    }

    private static String requiredText(JsonNode node, String field) {
        String value = text(node, field);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("V28 master seed field " + field + " is missing.");
        }
        return value.trim();
    }

    private record StartupMatch(UUID id, UUID ownerUserId) {}
    private record FounderMatch(UUID id, String identityStatus) {}

    private record CompanyResolution(UUID id, boolean inserted, String skipReason) {
        private static CompanyResolution found(UUID id, boolean inserted) {
            return new CompanyResolution(id, inserted, null);
        }

        private static CompanyResolution skipped(String reason) {
            return new CompanyResolution(null, false, reason);
        }
    }

    private record FounderResolution(UUID id, boolean inserted, String skipReason) {
        private static FounderResolution found(UUID id, boolean inserted) {
            return new FounderResolution(id, inserted, null);
        }

        private static FounderResolution skipped(String reason) {
            return new FounderResolution(null, false, reason);
        }
    }

    private static final class ImportCounts {
        private int companiesInserted;
        private int companiesReused;
        private int companiesSkipped;
        private int foundersInserted;
        private int foundersReused;
        private int foundersSkipped;
        private int founderContactsInserted;
        private int companyContactsInserted;
        private int evidenceInserted;
        private int evidenceSkipped;
        private int profileFactsInserted;
        private int identitySourcesInserted;
        private int companySourcesInserted;
        private int registrySourcesInserted;
        private int contactSourcesInserted;
        private int contactsSkipped;
    }
}
