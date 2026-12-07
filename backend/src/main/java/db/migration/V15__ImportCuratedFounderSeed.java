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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

public class V15__ImportCuratedFounderSeed extends BaseJavaMigration {
    private static final String SEED_RESOURCE = "/db/seed/founderreach_indian_startups_seed.json";
    private static final String EXPECTED_DATASET_VERSION = "1.0.0";
    private static final int EXPECTED_COMPANIES = 67;
    private static final int EXPECTED_FOUNDER_RELATIONSHIPS = 163;

    @Override
    public void migrate(Context context) throws Exception {
        Connection connection = context.getConnection();
        execute(connection, """
                ALTER TABLE startup
                    ADD COLUMN IF NOT EXISTS domain VARCHAR(255),
                    ADD COLUMN IF NOT EXISTS seed_record_id VARCHAR(32)
                """);
        execute(connection, """
                ALTER TABLE founder
                    ADD COLUMN IF NOT EXISTS seed_relationship_id VARCHAR(255),
                    ADD COLUMN IF NOT EXISTS source_review_status VARCHAR(64)
                """);
        execute(connection, """
                CREATE UNIQUE INDEX IF NOT EXISTS uq_startup_seed_record_id
                    ON startup(seed_record_id) WHERE seed_record_id IS NOT NULL
                """);
        execute(connection, """
                CREATE UNIQUE INDEX IF NOT EXISTS uq_founder_seed_relationship_id
                    ON founder(seed_relationship_id) WHERE seed_relationship_id IS NOT NULL
                """);
        execute(connection, """
                CREATE INDEX IF NOT EXISTS idx_startup_domain ON startup(domain)
                """);
        execute(connection, """
                CREATE UNIQUE INDEX IF NOT EXISTS uq_seed_source_record_startup
                    ON source_record(startup_id, field_name, source_url)
                    WHERE startup_id IS NOT NULL AND source_kind = 'CURATED_SEED'
                """);
        execute(connection, """
                CREATE UNIQUE INDEX IF NOT EXISTS uq_seed_source_record_founder
                    ON source_record(founder_id, field_name, source_url)
                    WHERE founder_id IS NOT NULL AND source_kind = 'CURATED_SEED'
                """);

        backfillDomains(connection);
        JsonNode dataset;
        try (InputStream input = getClass().getResourceAsStream(SEED_RESOURCE)) {
            if (input == null) {
                throw new IllegalStateException("Curated founder seed resource is missing: " + SEED_RESOURCE);
            }
            dataset = new ObjectMapper().readTree(input);
        }

        JsonNode records = dataset.path("records");
        int expectedCount = dataset.path("record_count").asInt(-1);
        if (!EXPECTED_DATASET_VERSION.equals(text(dataset, "dataset_version"))
                || !records.isArray() || expectedCount != EXPECTED_COMPANIES
                || records.size() != EXPECTED_COMPANIES) {
            throw new IllegalStateException("Curated founder seed version or company count does not match V15.");
        }

        int founderRelationships = 0;
        for (JsonNode record : records) {
            founderRelationships += importCompany(connection, record);
        }
        if (founderRelationships != EXPECTED_FOUNDER_RELATIONSHIPS) {
            throw new IllegalStateException("Curated founder seed relationship count does not match V15.");
        }
    }

    private static int importCompany(Connection connection, JsonNode record) throws SQLException {
        String seedId = requiredText(record, "record_id");
        String companyName = requiredText(record, "company_name");
        String websiteUrl = text(record, "website_url");
        String companyDomain = domain(websiteUrl);
        if (websiteUrl != null && !websiteUrl.isBlank() && companyDomain == null) {
            throw new IllegalStateException("Curated company website URL is invalid: " + websiteUrl);
        }
        String sector = text(record, "sector");
        String location = text(record, "country");
        String recordStatus = text(record, "record_status");
        String notes = text(record, "notes");
        List<String> companySources = textArray(record.path("founder_source_urls"));
        if (companySources.isEmpty()) {
            throw new IllegalStateException("Curated seed record has no source URLs: " + seedId);
        }

        UUID startupId = upsertStartup(connection, seedId, companyName, companyDomain,
                websiteUrl, sector, location, recordStatus);
        addAlias(connection, startupId, companyName, websiteUrl);
        String parenthetical = parentheticalAlias(companyName);
        if (parenthetical != null) addAlias(connection, startupId, parenthetical, websiteUrl);

        String companyEvidence = seedId + "; curated company source; founder verification status="
                + text(record, "founder_verification_status");
        for (String sourceUrl : companySources) {
            addSource(connection, startupId, null, "curated_company_source", sourceUrl, companyEvidence);
        }
        String notesSource = websiteUrl == null || websiteUrl.isBlank()
                ? companySources.get(0) : websiteUrl;
        if (notes != null && !notes.isBlank()) {
            addSource(connection, startupId, null, "curated_seed_notes_" + seedId.toLowerCase(Locale.ROOT),
                    notesSource, notes);
        }

        JsonNode founders = record.path("founders");
        if (!founders.isArray()) {
            throw new IllegalStateException("Curated seed founders are missing for " + seedId);
        }
        String reviewStatus = requiredText(record, "founder_verification_status");
        String emailStatus = requiredText(record, "email_discovery_status");
        int founderRelationships = 0;
        for (JsonNode founder : founders) {
            String founderName = requiredText(founder, "name");
            String role = text(founder, "role");
            String email = text(record, "contact_email");
            String emailSource = text(record, "contact_source_url");
            String relationshipId = seedId + ":" + normalize(founderName);
            UUID founderId = upsertFounder(connection, startupId, relationshipId, founderName,
                    role, reviewStatus, recordStatus, email, emailSource, emailStatus);
            List<String> founderSources = textArray(record.path("founder_source_urls"));
            String evidence = "Seed " + seedId + "; source basis: "
                    + String.join(", ", textArray(record.path("founder_source_basis")))
                    + "; founder review status: " + reviewStatus
                    + (role == null ? "" : "; curated role attribution: " + role);
            String founderField = "curated_" + seedId.toLowerCase(Locale.ROOT) + "_founder";
            for (String sourceUrl : founderSources) {
                addSource(connection, null, founderId, founderField, sourceUrl, evidence);
            }
            if (email != null && !email.isBlank() && emailSource != null && !emailSource.isBlank()) {
                addSource(connection, null, founderId, "curated_contact_email", emailSource,
                        "Seed " + seedId + "; email discovery status: " + emailStatus);
            }
            founderRelationships++;
        }
        return founderRelationships;
    }

    private static UUID upsertStartup(Connection connection, String seedId, String name, String domain,
                                      String websiteUrl, String sector, String location,
                                      String recordStatus) throws SQLException {
        UUID existingId = findStartup(connection, seedId, domain, normalize(name));
        if (existingId != null) {
            try (PreparedStatement statement = connection.prepareStatement("""
                    UPDATE startup
                    SET seed_record_id = COALESCE(seed_record_id, ?),
                        domain = COALESCE(NULLIF(btrim(domain), ''), ?),
                        website_url = COALESCE(NULLIF(btrim(website_url), ''), ?),
                        industry = COALESCE(NULLIF(btrim(industry), ''), ?),
                        location = COALESCE(NULLIF(btrim(location), ''), ?),
                        normalized_name = COALESCE(NULLIF(normalized_name, ''), ?)
                    WHERE id = ?
                    """)) {
                statement.setString(1, seedId);
                statement.setString(2, domain);
                statement.setString(3, websiteUrl);
                statement.setString(4, sector);
                statement.setString(5, location);
                statement.setString(6, normalize(name));
                statement.setObject(7, existingId);
                statement.executeUpdate();
            }
            return existingId;
        }

        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO startup(name, website_url, domain, industry, location, record_status,
                                    normalized_name, seed_record_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (seed_record_id) WHERE seed_record_id IS NOT NULL DO UPDATE
                SET domain = COALESCE(NULLIF(btrim(startup.domain), ''), EXCLUDED.domain),
                    website_url = COALESCE(NULLIF(btrim(startup.website_url), ''), EXCLUDED.website_url),
                    industry = COALESCE(NULLIF(btrim(startup.industry), ''), EXCLUDED.industry),
                    location = COALESCE(NULLIF(btrim(startup.location), ''), EXCLUDED.location),
                    normalized_name = COALESCE(NULLIF(startup.normalized_name, ''), EXCLUDED.normalized_name)
                RETURNING id
                """)) {
            statement.setString(1, name);
            statement.setString(2, websiteUrl);
            statement.setString(3, domain);
            statement.setString(4, sector);
            statement.setString(5, location);
            statement.setString(6, recordStatus == null ? "CANDIDATE" : recordStatus);
            statement.setString(7, normalize(name));
            statement.setString(8, seedId);
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) throw new SQLException("Could not import curated startup " + seedId);
                return result.getObject(1, UUID.class);
            }
        }
    }

    private static UUID findStartup(Connection connection, String seedId, String domain,
                                    String normalizedName) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT s.id
                FROM startup s
                WHERE s.seed_record_id = ?
                   OR ((s.seed_record_id IS NULL OR s.seed_record_id = ?)
                       AND ((? IS NOT NULL AND s.domain = ?)
                            OR s.normalized_name = ?
                            OR EXISTS (SELECT 1 FROM company_alias ca
                                       WHERE ca.startup_id = s.id
                                         AND ca.normalized_alias = ?)))
                ORDER BY CASE WHEN s.seed_record_id = ? THEN 0
                              WHEN ? IS NOT NULL AND s.domain = ? THEN 1
                              WHEN s.normalized_name = ? THEN 2
                              ELSE 3 END,
                         (s.owner_user_id IS NULL) DESC, s.created_at
                LIMIT 1
                """)) {
            statement.setString(1, seedId);
            statement.setString(2, seedId);
            statement.setString(3, domain);
            statement.setString(4, domain);
            statement.setString(5, normalizedName);
            statement.setString(6, normalizedName);
            statement.setString(7, seedId);
            statement.setString(8, domain);
            statement.setString(9, domain);
            statement.setString(10, normalizedName);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? result.getObject(1, UUID.class) : null;
            }
        }
    }

    private static UUID upsertFounder(Connection connection, UUID startupId, String relationshipId,
                                      String name, String role, String reviewStatus, String recordStatus,
                                      String email, String emailSource, String emailStatus) throws SQLException {
        String contactResearchStatus = supportedContactStatus(emailStatus);
        UUID existingId = findFounder(connection, startupId, relationshipId, normalize(name));
        if (existingId != null) {
            try (PreparedStatement statement = connection.prepareStatement("""
                    UPDATE founder
                    SET seed_relationship_id = COALESCE(seed_relationship_id, ?),
                        source_review_status = COALESCE(source_review_status, ?),
                        role = COALESCE(NULLIF(btrim(role), ''), ?),
                        email = COALESCE(NULLIF(btrim(email), ''), ?),
                        email_source = COALESCE(NULLIF(btrim(email_source), ''), ?)
                    WHERE id = ?
                    """)) {
                statement.setString(1, relationshipId);
                statement.setString(2, reviewStatus);
                statement.setString(3, role);
                statement.setString(4, email);
                statement.setString(5, emailSource);
                statement.setObject(6, existingId);
                statement.executeUpdate();
            }
            return existingId;
        }

        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO founder(startup_id, full_name, role, email, email_source, email_status,
                                    contact_research_status, identity_status, record_status,
                                    seed_relationship_id, source_review_status)
                VALUES (?, ?, ?, ?, ?, ?, ?, 'MANUAL_UNREVIEWED', ?, ?, ?)
                ON CONFLICT (seed_relationship_id) WHERE seed_relationship_id IS NOT NULL DO UPDATE
                SET source_review_status = COALESCE(founder.source_review_status, EXCLUDED.source_review_status),
                    role = COALESCE(NULLIF(btrim(founder.role), ''), EXCLUDED.role),
                    email = COALESCE(NULLIF(btrim(founder.email), ''), EXCLUDED.email),
                    email_source = COALESCE(NULLIF(btrim(founder.email_source), ''), EXCLUDED.email_source)
                RETURNING id
                """)) {
            statement.setObject(1, startupId);
            statement.setString(2, name);
            statement.setString(3, role);
            statement.setString(4, email);
            statement.setString(5, emailSource);
            statement.setString(6, emailStatus);
            statement.setString(7, contactResearchStatus);
            statement.setString(8, recordStatus == null ? "CANDIDATE" : recordStatus);
            statement.setString(9, relationshipId);
            statement.setString(10, reviewStatus);
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) throw new SQLException("Could not import curated founder " + relationshipId);
                return result.getObject(1, UUID.class);
            }
        }
    }

    private static UUID findFounder(Connection connection, UUID startupId, String relationshipId,
                                    String normalizedName) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT id FROM founder
                WHERE seed_relationship_id = ?
                   OR (startup_id = ? AND lower(regexp_replace(btrim(full_name), '[^a-zA-Z0-9]+', ' ', 'g')) = ?)
                ORDER BY CASE WHEN seed_relationship_id = ? THEN 0 ELSE 1 END,
                         CASE WHEN identity_status = 'HUMAN_CONFIRMED' THEN 0 ELSE 1 END,
                         created_at
                LIMIT 1
                """)) {
            statement.setString(1, relationshipId);
            statement.setObject(2, startupId);
            statement.setString(3, normalizedName);
            statement.setString(4, relationshipId);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? result.getObject(1, UUID.class) : null;
            }
        }
    }

    private static void addAlias(Connection connection, UUID startupId, String alias,
                                 String sourceUrl) throws SQLException {
        String normalizedAlias = normalize(alias);
        if (normalizedAlias.isBlank()) return;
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

    private static void addSource(Connection connection, UUID startupId, UUID founderId,
                                  String fieldName, String sourceUrl, String evidence) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO source_record(startup_id, founder_id, field_name, source_url,
                                          source_kind, evidence_note)
                VALUES (?, ?, ?, ?, 'CURATED_SEED', ?)
                ON CONFLICT DO NOTHING
                """)) {
            statement.setObject(1, startupId);
            statement.setObject(2, founderId);
            statement.setString(3, fieldName);
            statement.setString(4, sourceUrl);
            statement.setString(5, evidence);
            statement.executeUpdate();
        }
    }

    private static void backfillDomains(Connection connection) throws SQLException {
        List<Website> websites = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT id, website_url FROM startup WHERE domain IS NULL AND website_url IS NOT NULL");
             ResultSet result = statement.executeQuery()) {
            while (result.next()) {
                websites.add(new Website(result.getObject(1, UUID.class), result.getString(2)));
            }
        }
        try (PreparedStatement statement = connection.prepareStatement(
                "UPDATE startup SET domain = ? WHERE id = ? AND domain IS NULL")) {
            for (Website website : websites) {
                String host = domain(website.url());
                if (host == null) continue;
                statement.setString(1, host);
                statement.setObject(2, website.id());
                statement.addBatch();
            }
            statement.executeBatch();
        }
    }

    private static String supportedContactStatus(String status) {
        return switch (status) {
            case "NOT_RESEARCHED", "RESEARCHING", "NOT_FOUND", "FOUND_UNVERIFIED", "RESEARCH_FAILED" -> status;
            default -> throw new IllegalStateException("Unsupported curated email discovery status: " + status);
        };
    }

    private static String domain(String websiteUrl) {
        if (websiteUrl == null || websiteUrl.isBlank()) return null;
        try {
            URI uri = URI.create(websiteUrl);
            String host = uri.getHost();
            if (host == null || !("http".equalsIgnoreCase(uri.getScheme())
                    || "https".equalsIgnoreCase(uri.getScheme()))) return null;
            return host.toLowerCase(Locale.ROOT).replaceFirst("^www\\.", "");
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static String normalize(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", " ").trim().replaceAll("\\s+", " ");
    }

    private static String parentheticalAlias(String companyName) {
        int start = companyName.lastIndexOf('(');
        int end = companyName.lastIndexOf(')');
        return start >= 0 && end > start ? companyName.substring(start + 1, end).trim() : null;
    }

    private static List<String> textArray(JsonNode array) {
        LinkedHashSet<String> values = new LinkedHashSet<>();
        if (array.isArray()) {
            for (JsonNode value : array) {
                if (value.isTextual() && !value.asText().isBlank()) values.add(value.asText().trim());
            }
        }
        return List.copyOf(values);
    }

    private static String requiredText(JsonNode node, String field) {
        String value = text(node, field);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Curated founder seed field is missing: " + field);
        }
        return value.trim();
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    private static void execute(Connection connection, String sql) throws SQLException {
        try (var statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private record Website(UUID id, String url) {}
}
