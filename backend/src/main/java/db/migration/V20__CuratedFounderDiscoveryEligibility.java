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

public class V20__CuratedFounderDiscoveryEligibility extends BaseJavaMigration {
    private static final String SEED_RESOURCE = "/db/seed/founderreach_curated_founders.json";
    private static final String EXPECTED_DATASET_VERSION = "0.2.0";
    private static final int EXPECTED_FOUNDERS = 17;
    private static final Pattern DOMAIN = Pattern.compile(
            "(?=.{1,253}$)(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z]{2,63}");

    @Override
    public void migrate(Context context) throws Exception {
        Connection connection = context.getConnection();
        execute(connection, """
                ALTER TABLE founder
                    ADD COLUMN IF NOT EXISTS curated_discoverable BOOLEAN NOT NULL DEFAULT FALSE
                """);

        JsonNode dataset;
        try (InputStream input = getClass().getResourceAsStream(SEED_RESOURCE)) {
            if (input == null) {
                throw new IllegalStateException("Curated founder seed resource is missing: " + SEED_RESOURCE);
            }
            dataset = new ObjectMapper().readTree(input);
        }
        JsonNode founders = dataset.path("founders");
        if (!EXPECTED_DATASET_VERSION.equals(text(dataset, "version"))
                || !founders.isArray() || founders.size() != EXPECTED_FOUNDERS
                || dataset.path("selected_founder_count").asInt(-1) != EXPECTED_FOUNDERS) {
            throw new IllegalStateException("Curated founder dataset version or count does not match V20.");
        }

        List<EligibilityTarget> targets = new ArrayList<>();
        Set<String> datasetFounderIds = new HashSet<>();
        Set<UUID> resolvedFounderIds = new HashSet<>();
        for (JsonNode founder : founders) {
            String founderId = requiredText(founder, "founder_id");
            if (!founderId.matches("FR\\d{3}") || !datasetFounderIds.add(founderId)) {
                throw new IllegalStateException("V20 found an invalid or duplicate curated founder ID: " + founderId);
            }
            String companyName = requiredText(founder, "company_name");
            String domain = normalizedDomain(requiredText(founder, "company_domain"));
            String founderName = requiredText(founder, "founder_name");

            List<StartupMatch> companies = findStartupMatches(connection, founderId, companyName, domain);
            for (StartupMatch company : companies) {
                if (founderId.equals(company.seedRecordId())
                        && !matchesCompanyIdentity(company, companyName, domain)) {
                    throw unresolved(founderId, companyName, founderName,
                            "stable seed ID belongs to a different company");
                }
            }

            List<StartupMatch> identityMatches = companies.stream()
                    .filter(company -> matchesCompanyIdentity(company, companyName, domain))
                    .toList();
            if (identityMatches.stream().anyMatch(company -> company.ownerUserId() != null)) {
                throw unresolved(founderId, companyName, founderName,
                        "matching company is user-owned");
            }
            if (identityMatches.size() != 1) {
                throw unresolved(founderId, companyName, founderName,
                        identityMatches.isEmpty()
                                ? "company identity was not found"
                                : "company identity matched multiple startups");
            }

            UUID startupId = identityMatches.get(0).id();
            List<UUID> founderMatches = findFounderMatches(connection, startupId, founderName);
            if (founderMatches.size() != 1) {
                throw unresolved(founderId, companyName, founderName,
                        founderMatches.isEmpty()
                                ? "normalized founder name was not found in the matched startup"
                                : "normalized founder name matched multiple founders in the matched startup");
            }
            UUID founderRecordId = founderMatches.get(0);
            if (!resolvedFounderIds.add(founderRecordId)) {
                throw unresolved(founderId, companyName, founderName,
                        "the founder record was already matched to another curated relationship");
            }
            targets.add(new EligibilityTarget(founderId, companyName, founderName,
                    startupId, founderRecordId));
        }

        if (targets.size() != EXPECTED_FOUNDERS || resolvedFounderIds.size() != EXPECTED_FOUNDERS) {
            throw new IllegalStateException("V20 resolved " + targets.size() + " distinct curated relationships; "
                    + EXPECTED_FOUNDERS + " are required. No founders were marked discoverable.");
        }

        for (EligibilityTarget target : targets) {
            if (!markDiscoverable(connection, target.founderRecordId(), target.startupId())) {
                throw unresolved(target.datasetFounderId(), target.companyName(), target.founderName(),
                        "the validated shared founder changed before eligibility could be applied");
            }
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

    private static List<UUID> findFounderMatches(Connection connection, UUID startupId,
                                                 String founderName) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT id
                FROM founder
                WHERE startup_id = ?
                  AND btrim(lower(regexp_replace(btrim(full_name), '[^a-zA-Z0-9]+', ' ', 'g'))) = ?
                """)) {
            statement.setObject(1, startupId);
            statement.setString(2, normalize(founderName));
            try (ResultSet result = statement.executeQuery()) {
                List<UUID> matches = new ArrayList<>();
                while (result.next()) matches.add(result.getObject("id", UUID.class));
                return matches;
            }
        }
    }

    private static boolean markDiscoverable(Connection connection, UUID founderId,
                                            UUID startupId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                UPDATE founder f
                SET curated_discoverable = TRUE
                WHERE f.id = ? AND f.startup_id = ?
                  AND EXISTS (SELECT 1 FROM startup s
                              WHERE s.id = f.startup_id AND s.owner_user_id IS NULL)
                """)) {
            statement.setObject(1, founderId);
            statement.setObject(2, startupId);
            return statement.executeUpdate() == 1;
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
        return new IllegalStateException("V20 cannot safely resolve curated founder " + founderId
                + " (" + founderName + ") at " + companyName + ": " + reason
                + ". Flyway must roll back the migration rather than apply a partial cohort.");
    }

    private static void execute(Connection connection, String sql) throws SQLException {
        try (var statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isMissingNode() || value.isNull() ? null : value.asText();
    }

    private static String requiredText(JsonNode node, String field) {
        String value = text(node, field);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Curated founder field " + field + " is missing.");
        }
        return value.trim();
    }

    private static String normalizedDomain(String value) {
        String domain = value.trim().toLowerCase(Locale.ROOT);
        if (domain.startsWith("www.")) domain = domain.substring(4);
        if (domain.endsWith(".")) domain = domain.substring(0, domain.length() - 1);
        if (!DOMAIN.matcher(domain).matches()) {
            throw new IllegalStateException("Invalid curated company domain in V20: " + value);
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

    private static String websiteDomainOrEmpty(String value) {
        if (value == null || value.isBlank()) return "";
        try {
            URI uri = URI.create(value);
            if (!("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    || uri.getHost() == null) return "";
            return normalizedDomain(uri.getHost());
        } catch (IllegalArgumentException | IllegalStateException ex) {
            return "";
        }
    }

    private static String normalize(String value) {
        return value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim();
    }

    private record StartupMatch(UUID id, String name, String domain, String websiteUrl,
                                String normalizedName, String seedRecordId, UUID ownerUserId,
                                boolean aliasMatch) {}

    private record EligibilityTarget(String datasetFounderId, String companyName, String founderName,
                                     UUID startupId, UUID founderRecordId) {}
}
