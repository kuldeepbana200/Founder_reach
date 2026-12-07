package com.proofr.founderreach.discovery;

import com.proofr.founderreach.auth.CurrentUserService;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
public class DiscoveryImportService {
    private final JdbcTemplate jdbc;
    private final CurrentUserService currentUserService;

    public DiscoveryImportService(JdbcTemplate jdbc, CurrentUserService currentUserService) {
        this.jdbc = jdbc;
        this.currentUserService = currentUserService;
    }

    @Transactional
    public DiscoverySearchTypes.ImportResponse importCsv(MultipartFile file) {
        if (file.isEmpty()) throw new IllegalArgumentException("CSV file is empty.");
        String type = file.getContentType();
        if (type != null && !type.equalsIgnoreCase("text/csv")
                && !type.equalsIgnoreCase("application/vnd.ms-excel")
                && !type.equalsIgnoreCase("application/csv")) {
            throw new IllegalArgumentException("Upload a CSV file.");
        }
        UUID userId = currentUserService.requireUser().getId();
        int imported = 0;
        int duplicates = 0;
        int rejected = 0;
        List<String> rejectedRecords = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8))) {
            String header = reader.readLine();
            if (header == null) throw new IllegalArgumentException("CSV file has no header row.");
            List<String> columns = parseCsv(header);
            MapIndex index = MapIndex.from(columns);
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank()) continue;
                List<String> values = parseCsv(line);
                String name = value(values, index.name());
                String sourceUrl = value(values, index.sourceUrl());
                String websiteUrl = value(values, index.websiteUrl());
                if (name.isBlank()) {
                    rejected++;
                    rejectedRecords.add("Missing company name");
                    continue;
                }
                if (!sourceUrl.isBlank() && !isHttpUrl(sourceUrl)) {
                    rejected++;
                    rejectedRecords.add(name + ": invalid source URL");
                    continue;
                }
                if (!websiteUrl.isBlank() && !isHttpUrl(websiteUrl)) {
                    rejected++;
                    rejectedRecords.add(name + ": invalid website URL");
                    continue;
                }
                String normalized = normalize(name);
                List<UUID> existing = jdbc.query("""
                        SELECT id FROM startup
                        WHERE owner_user_id = ? AND normalized_name = ?
                        LIMIT 1
                        """, (rs, row) -> rs.getObject(1, UUID.class), userId, normalized);
                if (!existing.isEmpty()) {
                    duplicates++;
                    continue;
                }
                UUID startupId = jdbc.queryForObject("""
                        INSERT INTO startup(name, website_url, industry, location, description,
                                            record_status, owner_user_id, normalized_name, stage)
                        VALUES (?, ?, ?, ?, ?, 'CANDIDATE', ?, ?, ?)
                        RETURNING id
                        """, UUID.class, name,
                        blankOrNull(websiteUrl),
                        blankOrNull(value(values, index.industry())),
                        blankOrNull(value(values, index.location())),
                        blankOrNull(value(values, index.description())),
                        userId, normalized, blankOrNull(value(values, index.stage())));
                if (!sourceUrl.isBlank()) {
                    jdbc.update("""
                            INSERT INTO source_record(startup_id, field_name, source_url, source_kind, evidence_note)
                            VALUES (?, 'csv_import', ?, 'CSV_IMPORT', 'Imported from a permitted CSV data source')
                            """, startupId, sourceUrl);
                }
                String alias = value(values, index.alias());
                if (!alias.isBlank()) {
                    jdbc.update("""
                            INSERT INTO company_alias(startup_id, alias, normalized_alias, source_url)
                            VALUES (?, ?, ?, ?)
                            ON CONFLICT DO NOTHING
                            """, startupId, alias, normalize(alias), sourceUrl.isBlank() ? null : sourceUrl);
                }
                imported++;
            }
        } catch (IOException ex) {
            throw new IllegalArgumentException("Could not read the CSV file.", ex);
        }
        return new DiscoverySearchTypes.ImportResponse(imported, duplicates, rejected, rejectedRecords);
    }

    private static List<String> parseCsv(String line) {
        List<String> values = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (ch == '"') {
                quoted = !quoted;
            } else if (ch == ',' && !quoted) {
                values.add(current.toString().trim());
                current.setLength(0);
            } else {
                current.append(ch);
            }
        }
        values.add(current.toString().trim());
        return values;
    }

    private static String normalize(String value) {
        return value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim();
    }

    private static String blankOrNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String value(List<String> values, int index) {
        return index < 0 || index >= values.size() ? "" : values.get(index);
    }

    private static boolean isHttpUrl(String value) {
        try {
            URI uri = URI.create(value);
            return uri.getHost() != null
                    && uri.getUserInfo() == null
                    && ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()));
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private record MapIndex(int name, int alias, int industry, int location, int stage,
                            int description, int websiteUrl, int sourceUrl) {
        static MapIndex from(List<String> columns) {
            java.util.Map<String, Integer> index = new java.util.HashMap<>();
            for (int i = 0; i < columns.size(); i++) {
                index.put(columns.get(i).toLowerCase(Locale.ROOT).replaceAll("[^a-z]+", "_").replaceAll("^_|_$", ""),
                        i);
            }
            return new MapIndex(index.getOrDefault("company_name",
                            index.getOrDefault("name", -1)),
                    index.getOrDefault("alias", -1),
                    index.getOrDefault("industry", -1),
                    index.getOrDefault("location", -1),
                    index.getOrDefault("stage", -1),
                    index.getOrDefault("description", -1),
                    index.getOrDefault("website_url", index.getOrDefault("website", -1)),
                    index.getOrDefault("source_url", index.getOrDefault("source", -1)));
        }
    }
}
