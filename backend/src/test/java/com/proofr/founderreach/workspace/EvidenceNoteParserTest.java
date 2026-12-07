package com.proofr.founderreach.workspace;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.proofr.founderreach.workspace.DatabaseCandidate.CompanyEvidence;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class EvidenceNoteParserTest {
    @Test
    void parsesLegacyFounderFactAndDatasetProvenance() {
        EvidenceNoteParser.ParsedEvidence parsed = EvidenceNoteParser.parse(
                "dataset_version=19.0; dataset_accessed_date=2024-01-02; dataset_id=founder-1; "
                        + "fact_type=education; value=IIT Bombay")
                .orElseThrow();

        assertEquals("education", parsed.factType());
        assertEquals("IIT Bombay", parsed.value());
        assertEquals("dataset_version=19.0; dataset_accessed_date=2024-01-02; dataset_id=founder-1",
                parsed.evidenceOrigin());
    }

    @Test
    void parsesMasterFounderFactJsonAndSourceProvenance() {
        EvidenceNoteParser.ParsedEvidence parsed = EvidenceNoteParser.parse("""
                {"fact_type":"education","value":"Stanford University","source_url":"https://example.com/profile",
                 "source_type":"CLAUDE_RESEARCH_EVIDENCE","verification_status":"CORROBORATED",
                 "evidence_origin":"CLAUDE_RESEARCH"}
                """).orElseThrow();

        assertEquals("education", parsed.factType());
        assertEquals("Stanford University", parsed.value());
        assertEquals("https://example.com/profile", parsed.sourceUrl());
        assertEquals("CLAUDE_RESEARCH_EVIDENCE", parsed.sourceType());
        assertEquals("CORROBORATED", parsed.verificationStatus());
        assertEquals("CLAUDE_RESEARCH", parsed.evidenceOrigin());
    }

    @Test
    void parsesLegacyCompanyEvidence() {
        CompanyEvidence evidence = new CompanyEvidence(null, "curated_fact_company_product_01",
                "https://example.com/product", "CURATED_SEED",
                "dataset_version=19.0; fact_type=company_product; value=Developer tools", null);

        assertEquals("company_product", evidence.factType());
        assertEquals("Developer tools", evidence.value());
        assertEquals("https://example.com/product", evidence.sourceUrl());
        assertTrue(evidence.isEligibleForAutomaticUse());
    }

    @Test
    void parsesMasterCompanyEvidenceJsonUsingFactValueAndPreservesSourceType() {
        CompanyEvidence evidence = new CompanyEvidence(null, "master_evidence_01",
                "https://example.com/source", "MASTER_SEED",
                """
                {"fact_type":"company_product","fact_value":"Workflow automation",
                 "source_type":"COMPANY_PRIMARY","verification_status":"PRIMARY_SOURCE_VERIFIED",
                 "source_id":"FRS-0001"}
                """, null);

        assertEquals("company_product", evidence.factType());
        assertEquals("Workflow automation", evidence.value());
        assertEquals("COMPANY_PRIMARY", evidence.sourceType());
        assertEquals("PRIMARY_SOURCE_VERIFIED", evidence.verificationStatus());
        assertEquals("FRS-0001", evidence.evidenceOrigin());
    }

    @Test
    void excludesOnlyExplicitReviewAndDisputedStatuses() {
        assertFalse(EvidenceNoteParser.isAutomaticUseAllowed("NEEDS_REVIEW"));
        assertFalse(EvidenceNoteParser.isAutomaticUseAllowed("disputed"));
        assertTrue(EvidenceNoteParser.isAutomaticUseAllowed("VERIFIED"));
        assertTrue(EvidenceNoteParser.isAutomaticUseAllowed("CORROBORATED"));
        assertTrue(EvidenceNoteParser.isAutomaticUseAllowed(
                "SOURCE_URL_PROVIDED_NOT_INDEPENDENTLY_RECHECKED"));
        assertTrue(EvidenceNoteParser.isAutomaticUseAllowed(null));
    }

    @Test
    void malformedNullAndBlankNotesAreIgnored() {
        assertEmpty(EvidenceNoteParser.parse(null));
        assertEmpty(EvidenceNoteParser.parse("  "));
        assertEmpty(EvidenceNoteParser.parse("{not valid json"));
        assertEmpty(EvidenceNoteParser.parse("{\"fact_type\":\"education\"}"));
        assertEmpty(EvidenceNoteParser.parse("fact_type=education; no value marker"));
    }

    private static void assertEmpty(Optional<?> parsed) {
        assertTrue(parsed.isEmpty());
    }
}
