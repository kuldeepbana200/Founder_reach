package com.proofr.founderreach.workspace;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class FounderEvidenceNoteParserTest {

    @Test
    void parsesLegacyV19MarkerFormat() {
        var parsed = FounderEvidenceNoteParser.parse(
                "dataset_version=0.2.0; fact_type=education; value=IIT Bombay",
                "COMPANY_PRIMARY");

        assertTrue(parsed.isFact());
        assertEquals("education", parsed.factType());
        assertEquals("IIT Bombay", parsed.value());
        assertEquals("COMPANY_PRIMARY", parsed.sourceType());
        assertNull(parsed.verificationStatus());
        assertTrue(FounderEvidenceNoteParser.isEligibleVerificationStatus(parsed.verificationStatus()));
    }

    @Test
    void parsesV28MasterSeedJsonFormat() {
        var parsed = FounderEvidenceNoteParser.parse(
                """
                {"fact_type":"expertise","value":"Developer tools","source_type":"CLAUDE_RESEARCH_EVIDENCE",
                 "verification_status":"CORROBORATED","evidence_origin":"CLAUDE_RESEARCH"}
                """,
                "CURATED_SEED");

        assertTrue(parsed.isFact());
        assertEquals("expertise", parsed.factType());
        assertEquals("Developer tools", parsed.value());
        assertEquals("CLAUDE_RESEARCH_EVIDENCE", parsed.sourceType());
        assertEquals("CORROBORATED", parsed.verificationStatus());
        assertEquals("CLAUDE_RESEARCH", parsed.evidenceOrigin());
        assertTrue(FounderEvidenceNoteParser.isEligibleVerificationStatus(parsed.verificationStatus()));
    }

    @Test
    void rejectsNeedsReviewAndDisputedFactsFromMatching() {
        assertFalse(FounderEvidenceNoteParser.isEligibleVerificationStatus("NEEDS_REVIEW"));
        assertFalse(FounderEvidenceNoteParser.isEligibleVerificationStatus("DISPUTED"));
    }

    @Test
    void allowsAllKnownReviewedMasterStatuses() {
        for (String status : new String[] {
                "VERIFIED",
                "CORROBORATED",
                "PRIMARY_SOURCE_VERIFIED",
                "INSTITUTIONAL_SOURCE_VERIFIED",
                "INVESTOR_SOURCE_VERIFIED",
                "PRIMARY_AND_GOVERNMENT_SOURCE_VERIFIED",
                "FOUNDER_SOURCE_VERIFIED"
        }) {
            assertTrue(FounderEvidenceNoteParser.isEligibleVerificationStatus(status), status);
        }
    }

    @Test
    void doesNotTreatUnrelatedSourceNotesAsProfileFacts() {
        var parsed = FounderEvidenceNoteParser.parse(
                "{\"source\":\"company website\",\"note\":\"Homepage\"}",
                "CURATED_SEED");

        assertFalse(parsed.isFact());
        assertNull(parsed.factType());
        assertNull(parsed.value());
        assertEquals("CURATED_SEED", parsed.sourceType());
    }
}
