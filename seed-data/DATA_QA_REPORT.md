# FounderReach Master Seed — Data QA Report

Generated 2026-12-07 from the uploaded Claude archive, Gemini email CSV and existing FounderReach curated seed.

## Counts
- existing_curated_founder_rows: **17**
- claude_detailed_founder_rows: **20**
- gemini_email_founder_rows: **41**
- unique_detailed_founder_company_profiles: **66**
- unique_companies: **108**
- identity_only_candidates: **10**
- claude_seed_only_companies: **54**
- claude_evidence_records_supplied: **177**
- normalized_evidence_records: **346**
- gemini_founder_email_rows: **41**
- founder_email_contacts_in_master: **42**
- separate_company_contact_inboxes: **4**
- profile_claims_requiring_fact_level_source_review: **41**
- unresolved_claude_facts: **15**
- company_seed_only_review_rows: **54**
- email_review_rows: **8**
- email_deliverability_verified: **0**
- send_allowed_for_assignment: **0**

## Cross-source deduplication
- Existing curated ↔ Claude: 3 overlap(s).
- Existing curated ↔ Gemini: 9 overlap(s).
- Claude ↔ Gemini: 2 overlap(s).
- Triple overlap: 2 founder-company profile(s).
- Known overlap merge keys: Pawan Kumar Chandana / Skyroot Aerospace; Pratyush Kumar / Sarvam AI; Awais Ahmed / Pixxel (existing + Claude); Karan Vaidya / Composio; Ankit Nayan / SigNoz; Sudarshan Kamath / Smallest AI; Nishant Modak / Last9; Abhishek Nayak / Appsmith; Prukalpa Sankar / Atlan; Abhishek Poddar / Plum.

## Email treatment
- Gemini CSV rows retained as founder email contacts: 41.
- All are marked NOT_TESTED for deliverability, regardless of source confidence or valid email syntax.
- Existing Cashfree / Akash Sinha third-party directory email retained separately as an unverified lead.
- Separate company-level inboxes: 4; not merged into founder email contacts.
- No email record is authorized for real outreach during the assignment.

## Profile-fact treatment
- Old curated profile facts and Claude facts with fact-level source URLs are retained with statuses.
- Gemini education, prior companies, expertise, background and interests are preserved as unverified claims where the CSV does not supply a fact-level source URL. They are not marked as evidence-backed personalization facts.
- Sector labels and company match tags are company-level signals, not founder skills.

## Known cautions
- Ankit Nayan: source notes identify the email as a Privacy Officer contact; retain contact-purpose review flag.
- Ishan Rakshit: Gemini labels him a former Shopflo founder and notes a 2026 transition; do not treat this as a current Shopflo founder contact without review.
- Akash Sinha: old dataset email is a third-party directory lead only, not a verified published direct founder email.
- Older LinkedIn/podcast contact invitations and email domains noted for recheck remain flagged.
- Claude reports most sources were search excerpts; the research report explicitly says only one article was fetched in full. Preserve evidence statuses and do not overstate verification.
- 6 Claude evidence records are DISPUTED; 34 NEEDS_REVIEW; 3 NOT_FOUND; 86 CORROBORATED; 48 VERIFIED.

## What not to import into active founder matching
- 10 identity-only candidates: keep in review queue.
- 54 seed-only company rows: retain company candidates but do not create founder profiles from their unverified founder name lists.
- 41 Gemini claim bundles: require source-per-fact review before these claims are used in personalization.

## Seeding notes
- `founderreach_curated_founders_v1.json` and `.csv` are compatibility-oriented founder files with new canonical IDs and legacy source IDs preserved.
- `founderreach_master_seed_v1.json` is the authoritative normalized dataset; it includes companies, founders, contacts, evidence and review queues.
- `founderreach_curated_founders_v1.csv` retains the column names of the existing compact CSV. It does not carry all nested evidence; use the master JSON and companion CSVs for full-fidelity import.
- Import should be idempotent on company domain + normalized founder name; never key on source FR IDs alone.
- Before generating a Flyway migration, inspect the current application importer and actual migration inventory. Do not edit applied migrations or run seed SQL against production blindly.

## Importer compatibility

- Compatibility `profile_facts.fact_type` values are restricted to the existing V19 importer vocabulary. Claude experience entries are represented as `previous_employer` / `previous_role`; interest uses `professional_interest`.
- Database-facing `identity_status` is `PUBLIC_SOURCE_UNVERIFIED` for all records. `VERIFIED` / `CORROBORATED` remain research evidence grades in separate review fields; no record is marked human-confirmed.
- The compact compatibility CSV preserves the existing 14 columns and now includes the four company-level inboxes only in company-contact columns, not founder email columns.
