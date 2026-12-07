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
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class V22__RestoreCuratedFounderDatabase extends BaseJavaMigration {
    private static final Logger logger = LoggerFactory.getLogger(V22__RestoreCuratedFounderDatabase.class);
    private static final String SEED_RESOURCE = "/db/seed/founderreach_curated_founders.json";
    private static final String EXPECTED_DATASET_VERSION = "0.2.0";
    private static final int EXPECTED_FOUNDERS = 17;
    private static final Pattern DOMAIN = Pattern.compile(
            "(?=.{1,253}$)(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z]{2,63}");

    @Override
    public void migrate(Context context) throws Exception {
        JsonNode dataset = readDataset();
        JsonNode founders = dataset.path("founders");
        validateCohortIdentity(dataset, founders);

        Connection connection = context.getConnection();
        validateExistingIdentities(connection, founders);

        new V19__ImportCuratedFounders().migrate(context);
        new V20__CuratedFounderDiscoveryEligibility().migrate(context);
        verifyRestoredCohort(connection, founders);

        logger.info("V22 restored and verified {} curated founder-company relationships.", EXPECTED_FOUNDERS);
    }

    private static JsonNode readDataset() throws Exception {
        try (InputStream input = V22__RestoreCuratedFounderDatabase.class
                .getResourceAsStream(SEED_RESOURCE)) {
            if (input == null) {
                throw new IllegalStateException("Curated founder seed resource is missing: " + SEED_RESOURCE);
            }
            return new ObjectMapper().readTree(input);
        }
    }

    private static void validateCohortIdentity(JsonNode dataset, JsonNode founders) {
        if (!EXPECTED_DATASET_VERSION.equals(text(dataset, "version"))
                || dataset.path("selected_founder_count").asInt(-1) != EXPECTED_FOUNDERS
                || !founders.isArray() || founders.size() != EXPECTED_FOUNDERS) {
            throw new IllegalStateException("V22 requires curated founder dataset version "
                    + EXPECTED_DATASET_VERSION + " with exactly " + EXPECTED_FOUNDERS + " records.");
        }

        Set<String> founderIds = new HashSet<>();
        Set<String> companyDomains = new HashSet<>();
        Set<String> companyNames = new HashSet<>();
        Set<String> relationshipKeys = new HashSet<>();
        for (JsonNode founder : founders) {
            String founderId = requiredText(founder, "founder_id");
            String companyName = requiredText(founder, "company_name");
            String companyDomain = normalizedDomain(requiredText(founder, "company_domain"));
            String website = requiredText(founder, "company_website");
            String founderName = requiredText(founder, "founder_name");
            String relationshipKey = founderId + ":" + normalize(founderName);

            if (!founderId.matches("FR\\d{3}") || !founderIds.add(founderId)) {
                throw new IllegalStateException("V22 found an invalid or duplicate dataset founder ID: "
                        + founderId);
            }
            if (!companyDomains.add(companyDomain)
                    || !companyNames.add(normalize(companyName))) {
                throw new IllegalStateException("V22 found a duplicate curated company identity for "
                        + companyName + " (" + companyDomain + ").");
            }
            if (!relationshipKeys.add(relationshipKey)) {
                throw new IllegalStateException("V22 found a duplicate curated founder relationship: "
                        + relationshipKey);
            }
            if (!companyDomain.equals(websiteDomain(website))) {
                throw new IllegalStateException("V22 company website domain does not match the dataset domain for "
                        + companyName + ".");
            }
        }
    }

    private static void validateExistingIdentities(Connection connection, JsonNode founders)
            throws SQLException {
        Set<UUID> matchedStartupIds = new HashSet<>();
        Set<UUID> matchedFounderIds = new HashSet<>();
        int checked = 0;

        for (JsonNode record : founders) {
            String founderId = requiredText(record, "founder_id");
            String companyName = requiredText(record, "company_name");
            String companyDomain = normalizedDomain(requiredText(record, "company_domain"));
            String founderName = requiredText(record, "founder_name");
            String relationshipId = founderId + ":" + normalize(founderName);

            List<StartupMatch> companyMatches = findStartupMatches(
                    connection, founderId, companyName, companyDomain);
            List<StartupMatch> identityMatches = companyMatches.stream()
                    .filter(match -> matchesCompanyIdentity(match, companyName, companyDomain))
                    .toList();
            if (companyMatches.stream().anyMatch(match -> match.ownerUserId() != null)) {
                throw unresolved(founderId, companyName, founderName,
                        "a matching startup is user-owned");
            }
            if (companyMatches.size() != identityMatches.size()) {
                throw unresolved(founderId, companyName, founderName,
                        "the stable seed ID matches a different company identity");
            }
            if (identityMatches.size() > 1) {
                throw unresolved(founderId, companyName, founderName,
                        "multiple startups match the normalized company identity");
            }

            UUID startupId = identityMatches.isEmpty() ? null : identityMatches.get(0).id();
            if (startupId != null && !matchedStartupIds.add(startupId)) {
                throw unresolved(founderId, companyName, founderName,
                        "another dataset record resolves to the same startup");
            }

            List<FounderMatch> founderMatches = findFounderMatches(
                    connection, startupId, relationshipId, founderName);
            if (founderMatches.size() > 1) {
                throw unresolved(founderId, companyName, founderName,
                        "the deterministic relationship ID or normalized name matches multiple founders");
            }
            if (!founderMatches.isEmpty()) {
                FounderMatch match = founderMatches.get(0);
                if (match.ownerUserId() != null) {
                    throw unresolved(founderId, companyName, founderName,
                            "the matching founder belongs to a user-owned startup");
                }
                if (startupId == null || !startupId.equals(match.startupId())
                        || !normalize(founderName).equals(normalize(match.fullName()))) {
                    throw unresolved(founderId, companyName, founderName,
                            "the deterministic relationship ID belongs to a different founder or startup");
                }
                if (!matchedFounderIds.add(match.id())) {
                    throw unresolved(founderId, companyName, founderName,
                            "another dataset record resolves to the same founder");
                }
            }
            checked++;
        }

        if (checked != EXPECTED_FOUNDERS) {
            throw new IllegalStateException("V22 preflight checked " + checked + " curated relationships; "
                    + EXPECTED_FOUNDERS + " are required. No records have been written.");
        }
    }

    private static List<StartupMatch> findStartupMatches(Connection connection, String seedRecordId,
                                                         String name, String domain) throws SQLException {
        String normalizedName = normalize(name);
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT DISTINCT s.id, s.name, s.domain, s.website_url, s.normalized_name,
                       s.seed_record_id, s.owner_user_id,
                       EXISTS (
                           SELECT 1 FROM company_alias ca
                           WHERE ca.startup_id = s.id AND lower(btrim(ca.normalized_alias)) = ?
                       ) alias_match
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
            statement.setString(1, normalizedName);
            statement.setString(2, seedRecordId);
            statement.setString(3, domain);
            statement.setString(4, domain);
            statement.setString(5, normalizedName);
            statement.setString(6, normalizedName);
            statement.setString(7, normalizedName);
            try (ResultSet result = statement.executeQuery()) {
                List<StartupMatch> matches = new ArrayList<>();
                while (result.next()) {
                    matches.add(new StartupMatch(result.getObject("id", UUID.class),
                            result.getString("name"), result.getString("domain"),
                            result.getString("website_url"), result.getString("normalized_name"),
                            result.getString("seed_record_id"),
                            result.getObject("owner_user_id", UUID.class),
                            result.getBoolean("alias_match")));
                }
                return matches;
            }
        }
    }

    private static List<FounderMatch> findFounderMatches(Connection connection, UUID startupId,
                                                         String relationshipId, String name)
            throws SQLException {
        String sql = startupId == null
                ? """
                  SELECT f.id, f.startup_id, f.full_name, s.owner_user_id
                  FROM founder f JOIN startup s ON s.id = f.startup_id
                  WHERE f.seed_relationship_id = ?
                  """
                : """
                  SELECT f.id, f.startup_id, f.full_name, s.owner_user_id
                  FROM founder f JOIN startup s ON s.id = f.startup_id
                  WHERE f.seed_relationship_id = ?
                     OR (f.startup_id = ?
                         AND btrim(lower(regexp_replace(
                             btrim(f.full_name), '[^a-zA-Z0-9]+', ' ', 'g'))) = ?)
                  """;
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, relationshipId);
            if (startupId != null) {
                statement.setObject(2, startupId);
                statement.setString(3, normalize(name));
            }
            try (ResultSet result = statement.executeQuery()) {
                List<FounderMatch> matches = new ArrayList<>();
                while (result.next()) {
                    matches.add(new FounderMatch(result.getObject("id", UUID.class),
                            result.getObject("startup_id", UUID.class), result.getString("full_name"),
                            result.getObject("owner_user_id", UUID.class)));
                }
                return matches;
            }
        }
    }

    private static void verifyRestoredCohort(Connection connection, JsonNode founders) throws SQLException {
        Set<UUID> startupIds = new HashSet<>();
        Set<UUID> founderIds = new HashSet<>();
        int verified = 0;

        for (JsonNode record : founders) {
            String founderId = requiredText(record, "founder_id");
            String companyName = requiredText(record, "company_name");
            String companyDomain = normalizedDomain(requiredText(record, "company_domain"));
            String founderName = requiredText(record, "founder_name");
            String relationshipId = founderId + ":" + normalize(founderName);

            List<StartupMatch> companies = findStartupMatches(
                    connection, founderId, companyName, companyDomain).stream()
                    .filter(match -> matchesCompanyIdentity(match, companyName, companyDomain))
                    .toList();
            if (companies.size() != 1 || companies.get(0).ownerUserId() != null
                    || !startupIds.add(companies.get(0).id())) {
                throw unresolved(founderId, companyName, founderName,
                        "post-import verification did not find one distinct shared startup");
            }

            List<FounderMatch> foundersForCompany = findFounderMatches(
                    connection, companies.get(0).id(), relationshipId, founderName);
            if (foundersForCompany.size() != 1) {
                throw unresolved(founderId, companyName, founderName,
                        "post-import verification did not find exactly one founder");
            }
            FounderMatch founder = foundersForCompany.get(0);
            if (founder.ownerUserId() != null
                    || !companies.get(0).id().equals(founder.startupId())
                    || !normalize(founderName).equals(normalize(founder.fullName()))
                    || !founderIds.add(founder.id())
                    || !isDiscoverable(connection, founder.id())) {
                throw unresolved(founderId, companyName, founderName,
                        "post-import founder identity, ownership, uniqueness, or discovery eligibility is invalid");
            }
            verified++;
        }

        if (verified != EXPECTED_FOUNDERS || startupIds.size() != EXPECTED_FOUNDERS
                || founderIds.size() != EXPECTED_FOUNDERS) {
            throw new IllegalStateException("V22 verified " + verified + " curated relationships and "
                    + founderIds.size() + " distinct founders; " + EXPECTED_FOUNDERS
                    + " of each are required.");
        }
    }

    private static boolean isDiscoverable(Connection connection, UUID founderId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT curated_discoverable FROM founder WHERE id = ?")) {
            statement.setObject(1, founderId);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() && result.getBoolean(1);
            }
        }
    }

    private static boolean matchesCompanyIdentity(StartupMatch match, String name, String domain) {
        return domain.equals(normalizedDomainOrEmpty(match.domain()))
                || domain.equals(websiteDomainOrEmpty(match.websiteUrl()))
                || normalize(name).equals(normalize(match.name()))
                || normalize(name).equals(normalize(match.normalizedName()))
                || match.aliasMatch();
    }

    private static IllegalStateException unresolved(String founderId, String companyName,
                                                    String founderName, String reason) {
        return new IllegalStateException("V22 cannot safely restore curated founder " + founderId
                + " (" + founderName + ") at " + companyName + ": " + reason
                + ". The migration must roll back without committing a partial cohort.");
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() || !value.isValueNode() ? null : value.asText();
    }

    private static String requiredText(JsonNode node, String field) {
        String value = text(node, field);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("V22 curated founder field " + field + " is missing.");
        }
        return value.trim();
    }

    private static String normalize(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", " ").trim().replaceAll("\\s+", " ");
    }

    private static String normalizedDomain(String value) {
        String domain = value.trim().toLowerCase(Locale.ROOT);
        if (domain.startsWith("www.")) domain = domain.substring(4);
        if (domain.endsWith(".")) domain = domain.substring(0, domain.length() - 1);
        if (!DOMAIN.matcher(domain).matches()) {
            throw new IllegalStateException("V22 found an invalid curated company domain: " + value);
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

    private static String websiteDomain(String website) {
        try {
            URI uri = URI.create(website);
            if (!("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    || uri.getHost() == null) {
                return "";
            }
            return normalizedDomain(uri.getHost());
        } catch (IllegalArgumentException ex) {
            return "";
        }
    }

    private static String websiteDomainOrEmpty(String website) {
        return website == null || website.isBlank() ? "" : websiteDomain(website);
    }

    private record StartupMatch(UUID id, String name, String domain, String websiteUrl,
                                String normalizedName, String seedRecordId, UUID ownerUserId,
                                boolean aliasMatch) {}

    private record FounderMatch(UUID id, UUID startupId, String fullName, UUID ownerUserId) {}
}
