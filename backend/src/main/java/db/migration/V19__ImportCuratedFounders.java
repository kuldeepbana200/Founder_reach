package db.migration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.InputStream;
import java.net.URI;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class V19__ImportCuratedFounders extends BaseJavaMigration {
    private static final Logger logger = LoggerFactory.getLogger(V19__ImportCuratedFounders.class);
    private static final String SEED_RESOURCE = "/db/seed/founderreach_curated_founders.json";
    private static final String EXPECTED_DATASET_VERSION = "0.2.0";
    private static final int EXPECTED_FOUNDERS = 17;
    private static final Pattern EMAIL = Pattern.compile(
            "(?i)^[A-Z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Z0-9](?:[A-Z0-9-]{0,61}[A-Z0-9])?(?:\\.[A-Z]{2,63})+$");
    private static final Set<String> SUPPORTED_FACT_TYPES = Set.of(
            "co_founder", "company_founder_identity", "company_product", "education",
            "expertise", "founding_context", "previous_company_founded", "previous_employer",
            "previous_role", "professional_background", "professional_focus",
            "professional_interest", "professional_interests");

    @Override
    public void migrate(Context context) throws Exception {
        JsonNode dataset;
        try (InputStream input = getClass().getResourceAsStream(SEED_RESOURCE)) {
            if (input == null) {
                throw new IllegalStateException("Curated founder seed resource is missing: " + SEED_RESOURCE);
            }
            dataset = new ObjectMapper().readTree(input);
        }

        JsonNode founders = dataset.path("founders");
        validateDataset(dataset, founders);

        ImportCounts counts = new ImportCounts();
        Connection connection = context.getConnection();
        for (JsonNode founder : founders) {
            importFounder(connection, dataset, founder, counts);
        }
        logger.info(
                "V19 curated founder import complete: startups inserted={}, founders inserted={}, "
                        + "existing founder/company pairs reused={}, facts and sources inserted={}, "
                        + "contacts inserted={}, ownership conflicts skipped={}, other ambiguous matches skipped={}",
                counts.startupsInserted, counts.foundersInserted, counts.pairsReused,
                counts.sourcesInserted, counts.contactsInserted,
                counts.ownershipSkips, counts.ambiguitySkips);
    }

    private static void validateDataset(JsonNode dataset, JsonNode founders) {
        if (!EXPECTED_DATASET_VERSION.equals(text(dataset, "version"))
                || dataset.path("selected_founder_count").asInt(-1) != EXPECTED_FOUNDERS
                || !founders.isArray() || founders.size() != EXPECTED_FOUNDERS) {
            throw new IllegalStateException("Curated founder dataset version or founder count does not match V19.");
        }

        Set<String> founderIds = new HashSet<>();
        Set<String> domains = new HashSet<>();
        for (JsonNode founder : founders) {
            String founderId = requiredText(founder, "founder_id");
            String companyName = requiredText(founder, "company_name");
            String declaredDomain = normalizedDomain(requiredText(founder, "company_domain"));
            String website = requiredText(founder, "company_website");
            String websiteDomain = domain(website);
            requiredText(founder, "founder_name");
            requiredText(founder, "founder_role");
            requiredText(founder, "review_status");

            if (!founderId.matches("FR\\d{3}") || !founderIds.add(founderId)) {
                throw new IllegalStateException("Curated founder ID is invalid or duplicated: " + founderId);
            }
            if (!founder.path("send_allowed_for_assignment").isBoolean()
                    || founder.path("send_allowed_for_assignment").asBoolean()) {
                throw new IllegalStateException("Curated dataset must keep founder sending disabled for " + founderId);
            }
            if (websiteDomain == null || !declaredDomain.equals(websiteDomain)) {
                throw new IllegalStateException("Company domain does not match its website for " + companyName);
            }
            if (!domains.add(declaredDomain)) {
                throw new IllegalStateException("Curated founder dataset has multiple records for company domain "
                        + declaredDomain);
            }
            validateUrlArray(founder.path("identity_source_urls"), "identity_source_urls", founderId);

            JsonNode facts = founder.path("profile_facts");
            if (!facts.isArray()) {
                throw new IllegalStateException("Profile facts are missing for " + founderId);
            }
            for (JsonNode fact : facts) {
                String factType = requiredText(fact, "fact_type");
                if (!SUPPORTED_FACT_TYPES.contains(factType)) {
                    throw new IllegalStateException("Unsupported curated profile fact type: " + factType);
                }
                requiredText(fact, "value");
                requiredText(fact, "source_type");
                requireHttpUrl(requiredText(fact, "source_url"), "profile fact source");
            }

            String stage = text(founder, "funding_stage");
            String stageSource = text(founder, "stage_source");
            if (stage != null && !stage.isBlank()) {
                if (stageSource == null || stageSource.isBlank()) {
                    throw new IllegalStateException("Funding stage source is missing for " + founderId);
                }
                requireHttpUrl(stageSource, "funding stage source");
            }
            validateFounderEmail(founder);
            validateCompanyEmail(founder);
        }
    }

    private static void validateFounderEmail(JsonNode founder) {
        String email = text(founder, "public_email");
        if (email == null || email.isBlank()) return;
        if (!EMAIL.matcher(email).matches()) {
            throw new IllegalStateException("Invalid curated founder email for "
                    + text(founder, "founder_id"));
        }
        requireHttpUrl(requiredText(founder, "email_source_url"), "founder email source");
        requiredText(founder, "email_source_type");
        requiredText(founder, "email_status");
    }

    private static void validateCompanyEmail(JsonNode founder) {
        String email = text(founder, "company_contact_email");
        if (email == null || email.isBlank()) return;
        if (!EMAIL.matcher(email).matches()) {
            throw new IllegalStateException("Invalid curated company contact email for "
                    + text(founder, "founder_id"));
        }
        requireHttpUrl(requiredText(founder, "company_contact_email_source_url"),
                "company contact email source");
        requiredText(founder, "company_contact_email_status");
    }

    private static void validateUrlArray(JsonNode array, String field, String founderId) {
        if (!array.isArray() || array.isEmpty()) {
            throw new IllegalStateException("Curated founder field " + field + " is empty for " + founderId);
        }
        for (JsonNode node : array) {
            if (!node.isTextual()) {
                throw new IllegalStateException("Curated founder field " + field + " contains a non-text value.");
            }
            requireHttpUrl(node.asText(), field);
        }
    }

    private static void importFounder(Connection connection, JsonNode dataset, JsonNode record,
                                      ImportCounts counts) throws SQLException {
        String founderId = requiredText(record, "founder_id");
        String companyName = requiredText(record, "company_name");
        String companyDomain = normalizedDomain(requiredText(record, "company_domain"));
        String website = requiredText(record, "company_website");
        String seedRecordId = founderId;
        String relationshipId = founderId + ":" + normalize(requiredText(record, "founder_name"));

        List<StartupMatch> companyMatches = findStartupMatches(connection, seedRecordId,
                companyName, companyDomain);
        FounderKeyConflict relationshipConflict = findRelationshipConflict(
                connection, relationshipId, companyMatches);
        if (relationshipConflict != null) {
            logSkip(founderId, companyName, relationshipConflict.reason());
            if (relationshipConflict.ownershipConflict()) counts.ownershipSkips++;
            else counts.ambiguitySkips++;
            return;
        }

        StartupResolution startup = resolveStartup(connection, seedRecordId, companyName,
                companyDomain, website, text(record, "sector"), text(record, "funding_stage"));
        if (startup.skipReason() != null) {
            logSkip(founderId, companyName, startup.skipReason());
            if (startup.ownershipConflict()) counts.ownershipSkips++;
            else counts.ambiguitySkips++;
            return;
        }
        if (startup.inserted()) counts.startupsInserted++;

        FounderResolution founder = resolveFounder(connection, startup.id(), relationshipId,
                requiredText(record, "founder_name"), text(record, "founder_role"),
                requiredText(record, "review_status"), record);
        if (founder.skipReason() != null) {
            logSkip(founderId, companyName, founder.skipReason());
            if (founder.ownershipConflict()) counts.ownershipSkips++;
            else counts.ambiguitySkips++;
            return;
        }
        if (founder.inserted()) counts.foundersInserted++;
        if (!startup.inserted() && !founder.inserted()) counts.pairsReused++;

        addAlias(connection, startup.id(), companyName, website);
        counts.sourcesInserted += addCompanySources(connection, startup.id(), record, dataset);
        counts.sourcesInserted += addFounderSources(connection, founder.id(), record, dataset);
        addContacts(connection, startup.id(), founder.id(), record, dataset, counts);
    }

    private static StartupResolution resolveStartup(Connection connection, String seedRecordId,
                                                      String name, String domain, String website,
                                                      String sector, String stage) throws SQLException {
        List<StartupMatch> matches = findStartupMatches(connection, seedRecordId, name, domain);
        if (!matches.isEmpty()) {
            List<StartupMatch> userOwned = matches.stream().filter(match -> match.ownerUserId() != null).toList();
            if (!userOwned.isEmpty()) {
                return StartupResolution.skipped(true,
                        "matching company includes a user-owned startup; manual review required");
            }
            if (matches.size() != 1) {
                return StartupResolution.skipped(false,
                        "multiple shared startups match the company; manual review required");
            }
            StartupMatch match = matches.get(0);
            if (seedRecordId.equals(match.seedRecordId())
                    && !matchesCompanyIdentity(match, name, domain)) {
                return StartupResolution.skipped(false,
                        "stable seed ID belongs to a different company; manual review required");
            }
            fillMissingStartupFields(connection, match.id(), seedRecordId, domain, website,
                    sector, stage, normalize(name));
            return StartupResolution.found(match.id(), false);
        }

        List<UUID> inserted = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO startup(name, website_url, domain, industry, stage, record_status,
                                    normalized_name, seed_record_id, owner_user_id)
                VALUES (?, ?, ?, ?, ?, 'CANDIDATE', ?, ?, NULL)
                ON CONFLICT DO NOTHING
                RETURNING id
                """)) {
            statement.setString(1, name);
            statement.setString(2, website);
            statement.setString(3, domain);
            statement.setString(4, blankToNull(sector));
            statement.setString(5, blankToNull(stage));
            statement.setString(6, normalize(name));
            statement.setString(7, seedRecordId);
            try (ResultSet result = statement.executeQuery()) {
                if (result.next()) inserted.add(result.getObject(1, UUID.class));
            }
        }
        if (inserted.size() == 1) return StartupResolution.found(inserted.get(0), true);

        List<StartupMatch> racedMatches = findStartupMatches(connection, seedRecordId, name, domain);
        if (racedMatches.size() == 1 && racedMatches.get(0).ownerUserId() == null) {
            fillMissingStartupFields(connection, racedMatches.get(0).id(), seedRecordId, domain,
                    website, sector, stage, normalize(name));
            return StartupResolution.found(racedMatches.get(0).id(), false);
        }
        if (racedMatches.stream().anyMatch(match -> match.ownerUserId() != null)) {
            return StartupResolution.skipped(true,
                    "startup insert conflicted with a user-owned company; manual review required");
        }
        if (racedMatches.size() > 1) {
            return StartupResolution.skipped(false,
                    "startup insert conflicted with multiple company matches; manual review required");
        }
        throw new SQLException("Could not insert or resolve curated startup " + seedRecordId);
    }

    private static List<StartupMatch> findStartupMatches(Connection connection, String seedRecordId,
                                                         String name, String domain) throws SQLException {
        String normalizedName = normalize(name);
        return queryStartupMatches(connection, seedRecordId, domain, normalizedName);
    }

    private static List<StartupMatch> queryStartupMatches(Connection connection, String seedRecordId,
                                                          String domain, String normalizedName)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT DISTINCT s.id, s.name, s.domain, s.normalized_name,
                       s.seed_record_id, s.owner_user_id
                FROM startup s
                WHERE s.seed_record_id = ?
                   OR (s.domain IS NOT NULL
                       AND lower(regexp_replace(
                           regexp_replace(btrim(s.domain), '^www[.]', '', 'i'), '[.]$', '')) = ?)
                   OR (s.website_url IS NOT NULL
                       AND lower(regexp_replace(
                           split_part(regexp_replace(btrim(s.website_url), '^https?://', '', 'i'), '/', 1),
                           '^www[.]', '', 'i')) = ?)
                   OR lower(btrim(s.normalized_name)) = ?
                   OR btrim(lower(regexp_replace(btrim(s.name), '[^a-zA-Z0-9]+', ' ', 'g'))) = ?
                   OR EXISTS (
                       SELECT 1 FROM company_alias ca
                       WHERE ca.startup_id = s.id AND lower(btrim(ca.normalized_alias)) = ?
                   )
                """)) {
            statement.setString(1, seedRecordId);
            statement.setString(2, domain);
            statement.setString(3, domain);
            statement.setString(4, normalizedName);
            statement.setString(5, normalizedName);
            statement.setString(6, normalizedName);
            try (ResultSet result = statement.executeQuery()) {
                List<StartupMatch> matches = new ArrayList<>();
                while (result.next()) {
                    matches.add(new StartupMatch(result.getObject("id", UUID.class),
                            result.getString("name"), result.getString("domain"),
                            result.getString("normalized_name"), result.getString("seed_record_id"),
                            result.getObject("owner_user_id", UUID.class)));
                }
                return matches;
            }
        }
    }

    private static FounderKeyConflict findRelationshipConflict(Connection connection, String relationshipId,
                                                               List<StartupMatch> companyMatches)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT f.startup_id, s.owner_user_id
                FROM founder f
                JOIN startup s ON s.id = f.startup_id
                WHERE f.seed_relationship_id = ?
                """)) {
            statement.setString(1, relationshipId);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    UUID founderStartupId = result.getObject("startup_id", UUID.class);
                    boolean belongsToCompanyMatch = companyMatches.stream()
                            .anyMatch(match -> match.id().equals(founderStartupId));
                    if (!belongsToCompanyMatch) {
                        boolean userOwned = result.getObject("owner_user_id", UUID.class) != null;
                        return new FounderKeyConflict(userOwned, userOwned
                                ? "stable founder relationship ID belongs to a user-owned company; manual review required"
                                : "stable founder relationship ID belongs to another company; manual review required");
                    }
                }
                return null;
            }
        }
    }

    private static void fillMissingStartupFields(Connection connection, UUID startupId, String seedRecordId,
                                                  String domain, String website, String sector,
                                                  String stage, String normalizedName) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                UPDATE startup
                SET seed_record_id = COALESCE(NULLIF(btrim(seed_record_id), ''), ?),
                    domain = COALESCE(NULLIF(btrim(domain), ''), ?),
                    website_url = COALESCE(NULLIF(btrim(website_url), ''), ?),
                    industry = COALESCE(NULLIF(btrim(industry), ''), ?),
                    stage = COALESCE(NULLIF(btrim(stage), ''), ?),
                    normalized_name = COALESCE(NULLIF(btrim(normalized_name), ''), ?),
                    updated_at = now()
                WHERE id = ? AND owner_user_id IS NULL
                  AND (NULLIF(btrim(seed_record_id), '') IS NULL
                       OR NULLIF(btrim(domain), '') IS NULL
                       OR NULLIF(btrim(website_url), '') IS NULL
                       OR (NULLIF(btrim(industry), '') IS NULL AND ? IS NOT NULL)
                       OR (NULLIF(btrim(stage), '') IS NULL AND ? IS NOT NULL)
                       OR NULLIF(btrim(normalized_name), '') IS NULL)
                """)) {
            statement.setString(1, seedRecordId);
            statement.setString(2, domain);
            statement.setString(3, website);
            statement.setString(4, blankToNull(sector));
            statement.setString(5, blankToNull(stage));
            statement.setString(6, normalizedName);
            statement.setObject(7, startupId);
            statement.setString(8, blankToNull(sector));
            statement.setString(9, blankToNull(stage));
            statement.executeUpdate();
        }
    }

    private static FounderResolution resolveFounder(Connection connection, UUID startupId,
                                                      String relationshipId, String name, String role,
                                                      String reviewStatus, JsonNode record)
            throws SQLException {
        List<FounderMatch> matches = findFounderMatches(connection, startupId, relationshipId, name);
        if (!matches.isEmpty()) {
            if (matches.size() != 1) {
                return FounderResolution.skipped(false,
                        "multiple founder records match the company and founder name; manual review required");
            }
            FounderMatch match = matches.get(0);
            if (!startupId.equals(match.startupId())) {
                return FounderResolution.skipped(false,
                        "stable relationship ID belongs to another company; manual review required");
            }
            fillMissingFounderFields(connection, match.id(), startupId, relationshipId, role, reviewStatus);
            fillPrimaryFounderEmailIfBlank(connection, match.id(), record);
            return FounderResolution.found(match.id(), false);
        }

        String publicEmail = text(record, "public_email");
        String emailStatus = publicEmail == null || publicEmail.isBlank() ? "NOT_FOUND" : "NOT_RESEARCHED";
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO founder(startup_id, full_name, role, email_status, contact_research_status,
                                    identity_status, record_status, seed_relationship_id, source_review_status)
                VALUES (?, ?, ?, ?, ?, 'PUBLIC_SOURCE_UNVERIFIED', 'CANDIDATE', ?, ?)
                ON CONFLICT DO NOTHING
                RETURNING id
                """)) {
            statement.setObject(1, startupId);
            statement.setString(2, name);
            statement.setString(3, blankToNull(role));
            statement.setString(4, emailStatus);
            statement.setString(5, emailStatus);
            statement.setString(6, relationshipId);
            statement.setString(7, reviewStatus);
            try (ResultSet result = statement.executeQuery()) {
                if (result.next()) {
                    UUID founderId = result.getObject(1, UUID.class);
                    fillPrimaryFounderEmailIfBlank(connection, founderId, record);
                    return FounderResolution.found(founderId, true);
                }
            }
        }

        List<FounderMatch> racedMatches = findFounderMatches(connection, startupId, relationshipId, name);
        if (racedMatches.size() == 1 && startupId.equals(racedMatches.get(0).startupId())) {
            fillMissingFounderFields(connection, racedMatches.get(0).id(), startupId,
                    relationshipId, role, reviewStatus);
            fillPrimaryFounderEmailIfBlank(connection, racedMatches.get(0).id(), record);
            return FounderResolution.found(racedMatches.get(0).id(), false);
        }
        if (racedMatches.size() > 1) {
            return FounderResolution.skipped(false,
                    "founder insert conflicted with multiple matches; manual review required");
        }
        throw new SQLException("Could not insert or resolve curated founder " + relationshipId);
    }

    private static List<FounderMatch> findFounderMatches(Connection connection, UUID startupId,
                                                         String relationshipId, String name)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT id, startup_id
                FROM founder
                WHERE seed_relationship_id = ?
                   OR (startup_id = ?
                       AND btrim(lower(regexp_replace(btrim(full_name), '[^a-zA-Z0-9]+', ' ', 'g'))) = ?)
                """)) {
            statement.setString(1, relationshipId);
            statement.setObject(2, startupId);
            statement.setString(3, normalize(name));
            try (ResultSet result = statement.executeQuery()) {
                List<FounderMatch> matches = new ArrayList<>();
                while (result.next()) {
                    matches.add(new FounderMatch(result.getObject("id", UUID.class),
                            result.getObject("startup_id", UUID.class)));
                }
                return matches;
            }
        }
    }

    private static void fillMissingFounderFields(Connection connection, UUID founderId, UUID startupId,
                                                 String relationshipId, String role, String reviewStatus)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                UPDATE founder f
                SET seed_relationship_id = COALESCE(NULLIF(btrim(seed_relationship_id), ''), ?),
                    role = COALESCE(NULLIF(btrim(role), ''), ?),
                    source_review_status = COALESCE(NULLIF(btrim(source_review_status), ''), ?),
                    updated_at = now()
                WHERE f.id = ? AND f.startup_id = ?
                  AND EXISTS (SELECT 1 FROM startup s
                              WHERE s.id = f.startup_id AND s.owner_user_id IS NULL)
                  AND (NULLIF(btrim(f.seed_relationship_id), '') IS NULL
                       OR (NULLIF(btrim(f.role), '') IS NULL AND ? IS NOT NULL)
                       OR NULLIF(btrim(f.source_review_status), '') IS NULL)
                """)) {
            statement.setString(1, relationshipId);
            statement.setString(2, blankToNull(role));
            statement.setString(3, reviewStatus);
            statement.setObject(4, founderId);
            statement.setObject(5, startupId);
            statement.setString(6, blankToNull(role));
            statement.executeUpdate();
        }
    }

    private static void fillPrimaryFounderEmailIfBlank(Connection connection, UUID founderId,
                                                       JsonNode record) throws SQLException {
        String email = text(record, "public_email");
        String sourceUrl = text(record, "email_source_url");
        String sourceType = text(record, "email_source_type");
        if (email == null || email.isBlank() || sourceUrl == null || sourceType == null
                || "THIRD_PARTY_COMPANY_DIRECTORY".equals(sourceType)) {
            return;
        }
        try (PreparedStatement statement = connection.prepareStatement("""
                UPDATE founder f
                SET email = ?,
                    email_source = COALESCE(NULLIF(btrim(f.email_source), ''), ?),
                    email_status = 'FOUND_UNVERIFIED',
                    contact_research_status = 'FOUND_UNVERIFIED',
                    updated_at = now()
                WHERE f.id = ? AND (f.email IS NULL OR btrim(f.email) = '')
                  AND upper(f.email_status) IN ('NOT_FOUND', 'NOT_RESEARCHED',
                                                'FOUND_UNVERIFIED', 'DOMAIN_CHECKED')
                  AND f.contact_research_status IN ('NOT_FOUND', 'NOT_RESEARCHED',
                                                    'FOUND_UNVERIFIED')
                  AND EXISTS (SELECT 1 FROM startup s
                              WHERE s.id = f.startup_id AND s.owner_user_id IS NULL)
                """)) {
            statement.setString(1, email);
            statement.setString(2, sourceUrl);
            statement.setObject(3, founderId);
            statement.executeUpdate();
        }
    }

    private static void addAlias(Connection connection, UUID startupId, String alias,
                                 String sourceUrl) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO company_alias(startup_id, alias, normalized_alias, source_url)
                VALUES (?, ?, ?, ?)
                ON CONFLICT (startup_id, normalized_alias) DO NOTHING
                """)) {
            statement.setObject(1, startupId);
            statement.setString(2, alias);
            statement.setString(3, normalize(alias));
            statement.setString(4, sourceUrl);
            statement.executeUpdate();
        }
    }

    private static int addCompanySources(Connection connection, UUID startupId, JsonNode record,
                                         JsonNode dataset) throws SQLException {
        int inserted = 0;
        String stage = text(record, "funding_stage");
        String stageSource = text(record, "stage_source");
        if (stage != null && !stage.isBlank() && stageSource != null && !stageSource.isBlank()) {
            inserted += addSource(connection, startupId, null, "curated_funding_stage",
                    stageSource, "dataset_version=" + text(dataset, "version")
                            + "; dataset_accessed_date=" + text(dataset, "accessed_date")
                            + "; fact_type=funding_stage; value=" + stage,
                    "CURATED_SEED");
        }
        JsonNode facts = record.path("profile_facts");
        for (int index = 0; index < facts.size(); index++) {
            JsonNode fact = facts.get(index);
            if (!"company_product".equals(text(fact, "fact_type"))) continue;
            inserted += addProfileFactSource(connection, startupId, null, fact, index, dataset);
        }
        return inserted;
    }

    private static int addFounderSources(Connection connection, UUID founderId,
                                         JsonNode record, JsonNode dataset) throws SQLException {
        int inserted = 0;
        String founderIdValue = requiredText(record, "founder_id");
        LinkedHashSet<String> identityUrls = new LinkedHashSet<>();
        for (JsonNode url : record.path("identity_source_urls")) {
            identityUrls.add(url.asText());
        }
        int identityIndex = 0;
        for (String sourceUrl : identityUrls) {
            identityIndex++;
            inserted += addSource(connection, null, founderId,
                    "curated_identity_source_" + String.format(Locale.ROOT, "%02d", identityIndex),
                    sourceUrl, "dataset_version=" + text(dataset, "version")
                            + "; dataset_accessed_date=" + text(dataset, "accessed_date")
                            + "; dataset_id=" + founderIdValue + "; fact_type=founder_identity",
                    "CURATED_SEED");
        }

        JsonNode facts = record.path("profile_facts");
        for (int index = 0; index < facts.size(); index++) {
            JsonNode fact = facts.get(index);
            if ("company_product".equals(text(fact, "fact_type"))) continue;
            inserted += addProfileFactSource(connection, null, founderId, fact, index, dataset);
        }
        return inserted;
    }

    private static int addProfileFactSource(Connection connection, UUID startupId, UUID founderId,
                                            JsonNode fact, int index, JsonNode dataset)
            throws SQLException {
        String factType = requiredText(fact, "fact_type");
        String fieldName = "curated_fact_" + factType + "_"
                + String.format(Locale.ROOT, "%02d", index + 1);
        String evidence = "dataset_version=" + text(dataset, "version")
                + "; dataset_accessed_date=" + text(dataset, "accessed_date")
                + "; fact_type=" + factType + "; value=" + exactRequiredText(fact, "value");
        return addSource(connection, startupId, founderId, fieldName,
                requiredText(fact, "source_url"), evidence, requiredText(fact, "source_type"));
    }

    private static void addContacts(Connection connection, UUID startupId, UUID founderId,
                                    JsonNode record, JsonNode dataset, ImportCounts counts)
            throws SQLException {
        String founderEmail = text(record, "public_email");
        if (founderEmail != null && !founderEmail.isBlank()) {
            boolean thirdPartyLead = "THIRD_PARTY_COMPANY_DIRECTORY"
                    .equals(text(record, "email_source_type"));
            String contactType = thirdPartyLead
                    ? "FOUNDER_DIRECTORY_LEAD" : "FOUNDER_PROFESSIONAL_EMAIL";
            String evidence = contactEvidence(record, dataset, "email_status", "email_evidence_note");
            counts.contactsInserted += addContact(connection, founderId, null, founderEmail,
                    "FOUNDER", contactType,
                    requiredText(record, "email_source_type"), requiredText(record, "email_source_url"),
                    text(record, "email_source_type"), evidence);
            counts.sourcesInserted += addSource(connection, null, founderId,
                    "curated_public_email_" + normalizeField(requiredText(record, "email_source_type")),
                    requiredText(record, "email_source_url"),
                    "dataset_version=" + text(dataset, "version") + "; email=" + founderEmail
                            + "; dataset_status=" + text(record, "email_status")
                            + "; " + text(record, "email_evidence_note"),
                    requiredText(record, "email_source_type"));
        }

        String companyEmail = text(record, "company_contact_email");
        if (companyEmail != null && !companyEmail.isBlank()) {
            String evidence = contactEvidence(record, dataset,
                    "company_contact_email_status", "email_evidence_note");
            counts.contactsInserted += addContact(connection, null, startupId, companyEmail, "COMPANY",
                    "COMPANY_PUBLIC_CONTACT",
                    requiredText(record, "company_contact_email_status"),
                    requiredText(record, "company_contact_email_source_url"),
                    requiredText(record, "company_name"), evidence);
            counts.sourcesInserted += addSource(connection, startupId, null,
                    "curated_company_contact_email_" + normalizeField(
                            requiredText(record, "company_contact_email_status")),
                    requiredText(record, "company_contact_email_source_url"),
                    "dataset_version=" + text(dataset, "version") + "; email=" + companyEmail
                            + "; contact_status=" + text(record, "company_contact_email_status")
                            + "; " + text(record, "email_evidence_note"),
                    "CURATED_SEED");
        }
    }

    private static String contactEvidence(JsonNode record, JsonNode dataset,
                                          String statusField, String noteField) {
        return "dataset_version=" + text(dataset, "version")
                + "; dataset_accessed_date=" + text(dataset, "accessed_date")
                + "; dataset_status=" + text(record, statusField)
                + "; email_currentness=" + text(record, "email_currentness")
                + "; send_allowed_for_assignment=" + record.path("send_allowed_for_assignment").asText()
                + "; " + text(record, noteField);
    }

    private static int addContact(Connection connection, UUID founderId, UUID startupId, String email,
                                  String ownerType, String contactType, String discoverySource,
                                  String sourceUrl, String sourceTitle, String evidence) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO contact_record(founder_id, startup_id, email, owner_type, contact_type,
                                           discovery_source, source_url, source_title,
                                           verification_status, evidence, confidence)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'FOUND_UNVERIFIED', ?, NULL)
                ON CONFLICT DO NOTHING
                """)) {
            statement.setObject(1, founderId);
            statement.setObject(2, startupId);
            statement.setString(3, email);
            statement.setString(4, ownerType);
            statement.setString(5, contactType);
            statement.setString(6, discoverySource);
            statement.setString(7, sourceUrl);
            statement.setString(8, sourceTitle);
            statement.setString(9, evidence);
            return statement.executeUpdate();
        }
    }

    private static int addSource(Connection connection, UUID startupId, UUID founderId,
                                 String fieldName, String sourceUrl, String evidence,
                                 String sourceKind) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO source_record(startup_id, founder_id, field_name, source_url,
                                          source_kind, evidence_note)
                VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT DO NOTHING
                """)) {
            statement.setObject(1, startupId);
            statement.setObject(2, founderId);
            statement.setString(3, fieldName);
            statement.setString(4, sourceUrl);
            statement.setString(5, sourceKind);
            statement.setString(6, evidence);
            return statement.executeUpdate();
        }
    }

    private static boolean matchesCompanyIdentity(StartupMatch match, String name, String domain) {
        return domain.equals(normalizedDomainOrEmpty(match.domain()))
                || normalize(name).equals(normalize(match.name()))
                || normalize(name).equals(normalize(match.normalizedName()));
    }

    private static void logSkip(String founderId, String companyName, String reason) {
        logger.warn("Skipping curated founder {} for {}: {}", founderId, companyName, reason);
    }

    private static void requireHttpUrl(String value, String field) {
        try {
            URI uri = URI.create(value);
            if (!("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    || uri.getHost() == null) {
                throw new IllegalArgumentException();
            }
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException("Invalid HTTP URL in curated " + field + ": " + value, ex);
        }
    }

    private static String domain(String websiteUrl) {
        try {
            URI uri = URI.create(websiteUrl);
            if (!("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    || uri.getHost() == null) return null;
            return normalizedDomain(uri.getHost());
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static String normalizedDomain(String value) {
        String domain = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        if (domain.startsWith("www.")) domain = domain.substring(4);
        if (domain.endsWith(".")) domain = domain.substring(0, domain.length() - 1);
        if (!domain.matches("(?=.{1,253}$)(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z]{2,63}")) {
            throw new IllegalStateException("Invalid curated company domain: " + value);
        }
        return domain;
    }

    private static String normalizedDomainOrEmpty(String value) {
        if (value == null || value.isBlank()) return "";
        try {
            return normalizedDomain(value);
        } catch (IllegalStateException ex) {
            return "";
        }
    }

    private static String normalize(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", " ").trim().replaceAll("\\s+", " ");
    }

    private static String normalizeField(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "_").replaceAll("^_+|_+$", "");
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() || !value.isValueNode() ? null : value.asText();
    }

    private static String requiredText(JsonNode node, String field) {
        String value = text(node, field);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Curated founder field is missing: " + field);
        }
        return value.trim();
    }

    private static String exactRequiredText(JsonNode node, String field) {
        String value = text(node, field);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Curated founder field is missing: " + field);
        }
        return value;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private record StartupMatch(UUID id, String name, String domain, String normalizedName,
                                String seedRecordId, UUID ownerUserId) {}

    private record FounderMatch(UUID id, UUID startupId) {}

    private record FounderKeyConflict(boolean ownershipConflict, String reason) {}

    private record StartupResolution(UUID id, boolean inserted, boolean ownershipConflict,
                                     String skipReason) {
        private static StartupResolution found(UUID id, boolean inserted) {
            return new StartupResolution(id, inserted, false, null);
        }

        private static StartupResolution skipped(boolean ownershipConflict, String reason) {
            return new StartupResolution(null, false, ownershipConflict, reason);
        }
    }

    private record FounderResolution(UUID id, boolean inserted, boolean ownershipConflict,
                                     String skipReason) {
        private static FounderResolution found(UUID id, boolean inserted) {
            return new FounderResolution(id, inserted, false, null);
        }

        private static FounderResolution skipped(boolean ownershipConflict, String reason) {
            return new FounderResolution(null, false, ownershipConflict, reason);
        }
    }

    private static final class ImportCounts {
        private int startupsInserted;
        private int foundersInserted;
        private int pairsReused;
        private int sourcesInserted;
        private int contactsInserted;
        private int ownershipSkips;
        private int ambiguitySkips;
    }
}
