package com.proofr.founderreach.workspace;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.proofr.founderreach.auth.AppUser;
import com.proofr.founderreach.auth.CurrentUserService;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class CandidateDatabaseServiceTest {
    @Test
    void retrievesBothFounderFactFormatsAndExcludesUnusableEvidence() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        CurrentUserService currentUserService = mock(CurrentUserService.class);
        AppUser user = mock(AppUser.class);
        UUID founderId = UUID.randomUUID();
        UUID startupId = UUID.randomUUID();
        when(currentUserService.requireUser()).thenReturn(user);
        when(user.getId()).thenReturn(UUID.randomUUID());

        DatabaseCandidate candidate = candidate(startupId, founderId);
        DatabaseCandidate.SourceRecord masterFact = sourceRecord("master_fact_f1_0_education",
                "MASTER_SEED", """
                {"fact_type":"education","value":"Stanford University",
                 "source_url":"https://example.com/education","source_type":"PROFILE_SOURCE",
                 "verification_status":"CORROBORATED","evidence_origin":"MASTER_SEED"}
                """);
        DatabaseCandidate.SourceRecord reviewedFact = sourceRecord("master_fact_f1_1_expertise",
                "MASTER_SEED", """
                {"fact_type":"expertise","value":"Unreviewed claim","source_url":"https://example.com/review",
                 "source_type":"PROFILE_SOURCE","verification_status":"NEEDS_REVIEW"}
                """);
        DatabaseCandidate.SourceRecord disputedFact = sourceRecord("master_fact_f1_2_expertise",
                "MASTER_SEED", """
                {"fact_type":"expertise","value":"Disputed claim","source_url":"https://example.com/disputed",
                 "source_type":"PROFILE_SOURCE","verification_status":"DISPUTED"}
                """);
        DatabaseCandidate.SourceRecord legacyFact = sourceRecord("curated_fact_education_01",
                "CURATED_SEED", "dataset_version=19.0; fact_type=education; value=IIT Bombay");
        DatabaseCandidate.CompanyEvidence legacyCompanyFact = companyEvidence("curated_fact_company_product_01",
                "CURATED_SEED",
                "dataset_version=19.0; fact_type=company_product; value=Developer tools");
        DatabaseCandidate.CompanyEvidence masterCompanyFact = companyEvidence(
                "master_fact_f1_3_company_product", "MASTER_SEED", """
                {"fact_type":"company_product","value":"Workflow automation",
                 "source_url":"https://example.com/product","source_type":"COMPANY_PRIMARY",
                 "verification_status":"INVESTOR_SOURCE_VERIFIED","evidence_origin":"MASTER_SEED"}
                """);
        DatabaseCandidate.CompanyEvidence reviewedCompanyFact = companyEvidence(
                "master_fact_f1_4_company_product", "MASTER_SEED", """
                {"fact_type":"company_product","value":"Unreviewed product",
                 "source_url":"https://example.com/reviewed-product",
                 "verification_status":"NEEDS_REVIEW"}
                """);

        doAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            if (sql.contains("FROM startup s JOIN founder f")) return List.of(candidate);
            if (sql.contains("FROM source_record WHERE startup_id = ? OR founder_id = ?")) return List.of();
            if (sql.contains("FROM contact_record")) return List.of();
            if (sql.contains("AND startup_id IS NULL")) {
                return List.of(masterFact, masterFact, reviewedFact, disputedFact, legacyFact);
            }
            if (sql.contains("WHERE startup_id = ? AND founder_id IS NULL")) {
                return List.of(legacyCompanyFact, masterCompanyFact, reviewedCompanyFact);
            }
            return List.of();
        }).when(jdbc).query(anyString(), any(RowMapper.class), any(Object[].class));

        List<DatabaseCandidate> results = new CandidateDatabaseService(jdbc, currentUserService)
                .listSharedDiscoverable();

        assertEquals(1, results.size());
        DatabaseCandidate retrieved = results.get(0);
        assertEquals(2, retrieved.founderProfileFacts().size());
        assertEquals("Stanford University", retrieved.founderProfileFacts().get(0).value());
        assertEquals("PROFILE_SOURCE", retrieved.founderProfileFacts().get(0).sourceType());
        assertEquals("MASTER_SEED", retrieved.founderProfileFacts().get(0).evidenceOrigin());
        assertEquals("IIT Bombay", retrieved.founderProfileFacts().get(1).value());
        assertEquals(2, retrieved.companyEvidence().size());
        assertTrue(retrieved.companyEvidence().stream()
                .anyMatch(evidence -> "Workflow automation".equals(evidence.value())));

        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        verify(jdbc, times(5)).query(sqlCaptor.capture(), any(RowMapper.class), any(Object[].class));
        assertTrue(sqlCaptor.getAllValues().stream().anyMatch(sql ->
                sql.contains("left(field_name, 12) = 'master_fact_'")));
    }

    private static DatabaseCandidate.SourceRecord sourceRecord(String fieldName, String sourceKind,
                                                                String evidenceNote) {
        return new DatabaseCandidate.SourceRecord(UUID.randomUUID(), fieldName,
                "https://example.com/source", sourceKind, evidenceNote, null);
    }

    private static DatabaseCandidate.CompanyEvidence companyEvidence(String fieldName, String sourceKind,
                                                                       String evidenceNote) {
        DatabaseCandidate.SourceRecord source = sourceRecord(fieldName, sourceKind, evidenceNote);
        return new DatabaseCandidate.CompanyEvidence(source.id(), source.fieldName(), source.sourceUrl(),
                source.sourceKind(), source.evidenceNote(), source.observedAt());
    }

    private static DatabaseCandidate candidate(UUID startupId, UUID founderId) {
        return new DatabaseCandidate(startupId, founderId, "Company", null, null, null, null, null,
                "VERIFIED", "VERIFIED", "Founder", "HUMAN_CONFIRMED", null, true,
                null, null, null, null, null, null, null, null, null, null,
                null, null, List.of(), List.of(), List.of(), List.of(), false);
    }
}
