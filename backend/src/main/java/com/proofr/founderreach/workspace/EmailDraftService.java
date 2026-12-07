package com.proofr.founderreach.workspace;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.proofr.founderreach.api.ApiException;
import com.proofr.founderreach.auth.AppUser;
import com.proofr.founderreach.auth.CurrentUserService;
import com.proofr.founderreach.profile.ProfileResponse;
import com.proofr.founderreach.profile.ProfileService;
import com.proofr.founderreach.resume.ResumeTypes;
import com.proofr.founderreach.workspace.EmailDraftSendTypes.SendResult;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.net.URI;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.regex.Pattern;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailPreparationException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.core.io.FileSystemResource;
import jakarta.mail.internet.MimeMessage;
import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
public class EmailDraftService {
    private static final String DRAFT_SELECT = """
            SELECT d.id, d.candidate_profile_id, d.founder_id, s.name company_name,
                   CASE WHEN f.identity_status IN ('NEEDS_REVIEW', 'UNRESOLVED', 'NON_PERSON')
                        THEN 'Founder information unavailable' ELSE f.full_name END founder_name,
                   d.subject, d.body, d.factual_basis::text factual_basis, d.updated_at,
                   d.reviewed_at, d.legacy_campaign_draft_id, d.legacy_campaign_name,
                   d.legacy_campaign_status, f.email founder_email, f.email_source,
                   f.email_status, f.identity_status, f.record_status,
                   last_send.status last_send_status, last_send.recipient_email last_send_recipient,
                   last_send.started_at last_send_started_at, last_send.completed_at last_send_completed_at,
                   EXISTS (
                       SELECT 1 FROM email_send_attempt prior_send
                       WHERE prior_send.candidate_profile_id = d.candidate_profile_id
                         AND prior_send.founder_id = d.founder_id
                         AND prior_send.status IN ('SENDING', 'SMTP_ACCEPTED', 'UNKNOWN')
                   ) send_requires_confirmation,
                   d.test_recipient, d.test_sent_at, d.test_send_status
            FROM email_draft d
            JOIN founder f ON f.id = d.founder_id
            JOIN startup s ON s.id = f.startup_id
            LEFT JOIN LATERAL (
                SELECT status, recipient_email, started_at, completed_at
                FROM email_send_attempt
                WHERE email_draft_id = d.id
                ORDER BY started_at DESC, id DESC
                LIMIT 1
            ) last_send ON TRUE
            """;

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private final ProfileService profileService;
    private final CandidateDatabaseService candidateService;
    private final CandidateFounderMatchingEngine matchingEngine;
    private final Environment environment;
    private final JavaMailSender mailSender;
    private final CurrentUserService currentUserService;
    private final OutreachActivityService activityService;
    private final TestEmailConfigurationService testEmailConfigurationService;
    private final TransactionTemplate transactionTemplate;

    public EmailDraftService(JdbcTemplate jdbc, ObjectMapper objectMapper, ProfileService profileService,
                             CandidateDatabaseService candidateService, CandidateFounderMatchingEngine matchingEngine,
                             Environment environment,
                             JavaMailSender mailSender, CurrentUserService currentUserService,
                             OutreachActivityService activityService,
                             TestEmailConfigurationService testEmailConfigurationService,
                             PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
        this.profileService = profileService;
        this.candidateService = candidateService;
        this.matchingEngine = matchingEngine;
        this.environment = environment;
        this.mailSender = mailSender;
        this.currentUserService = currentUserService;
        this.activityService = activityService;
        this.testEmailConfigurationService = testEmailConfigurationService;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @Transactional(readOnly = true)
    public List<EmailDraftResponse> list() {
        ProfileResponse profile = requireProfile();
        UUID userId = currentUserService.requireUser().getId();
        return jdbc.query(DRAFT_SELECT + """
                WHERE d.candidate_profile_id = ?
                  AND d.deleted_at IS NULL
                  AND (s.owner_user_id = ? OR s.owner_user_id IS NULL)
                ORDER BY d.updated_at DESC, d.id
                """, (rs, row) -> map(rs), profile.id(), userId);
    }

    @Transactional(readOnly = true)
    public EmailDraftResponse get(UUID draftId) {
        ProfileResponse profile = requireProfile();
        UUID userId = currentUserService.requireUser().getId();
        return getById(draftId, profile.id(), userId);
    }

    @Transactional(readOnly = true)
    public EmailDraftResponse getLatestForFounder(UUID founderId) {
        ProfileResponse profile = requireProfile();
        UUID userId = currentUserService.requireUser().getId();
        List<EmailDraftResponse> drafts = jdbc.query(DRAFT_SELECT + """
                WHERE d.candidate_profile_id = ? AND d.founder_id = ?
                  AND d.deleted_at IS NULL
                  AND (s.owner_user_id = ? OR s.owner_user_id IS NULL)
                ORDER BY d.updated_at DESC, d.id DESC
                LIMIT 1
                """, (rs, row) -> map(rs), profile.id(), founderId, userId);
        if (drafts.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No draft exists yet.");
        return drafts.get(0);
    }

    public List<EmailDraftResponse> getOwnedDrafts(List<UUID> draftIds) {
        List<EmailDraftResponse> drafts = list();
        Map<UUID, EmailDraftResponse> byId = new LinkedHashMap<>();
        for (EmailDraftResponse draft : drafts) byId.put(draft.id(), draft);
        List<EmailDraftResponse> selected = new ArrayList<>();
        for (UUID draftId : draftIds) {
            EmailDraftResponse draft = byId.get(draftId);
            if (draft == null) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "One or more selected drafts are unavailable to this account.");
            }
            selected.add(draft);
        }
        return selected;
    }

    public EmailDraftResponse generate(UUID founderId) {
        ProfileResponse profile = requireProfile();
        Boolean hasExistingDraft = jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM email_draft
                    WHERE candidate_profile_id = ? AND founder_id = ? AND deleted_at IS NULL
                )
                """, Boolean.class, profile.id(), founderId);
        DatabaseCandidate candidate;
        if (Boolean.TRUE.equals(hasExistingDraft)) {
            candidate = candidateService.get(founderId);
        } else {
            try {
                candidate = candidateService.getSavedForCurrentUser(founderId);
            } catch (ResponseStatusException exception) {
                if (exception.getStatusCode() != HttpStatus.NOT_FOUND) throw exception;
                candidate = candidateService.getDiscoverable(founderId);
            }
        }
        GeneratedEmail generated = generateContent(profile, candidate);
        String factsJson = writeJson(new StoredPersonalization(
                generated.factualBasis(), generated.personalizationEvidence()));
        return transactionTemplate.execute(transaction -> {
            List<UUID> existing = jdbc.query("""
                            SELECT id FROM email_draft
                            WHERE candidate_profile_id = ? AND founder_id = ? AND deleted_at IS NULL
                            ORDER BY updated_at DESC LIMIT 1
                            """, (rs, row) -> rs.getObject(1, UUID.class), profile.id(), founderId);
            UUID draftId;
            if (existing.isEmpty()) {
                draftId = jdbc.queryForObject("""
                        INSERT INTO email_draft(candidate_profile_id, founder_id, subject, body, factual_basis)
                        VALUES (?, ?, ?, ?, ?::jsonb) RETURNING id
                        """, UUID.class, profile.id(), founderId, generated.subject(), generated.body(), factsJson);
            } else {
                draftId = existing.get(0);
                jdbc.update("""
                        UPDATE email_draft SET subject = ?, body = ?, factual_basis = ?::jsonb,
                            reviewed_at = NULL, updated_at = now()
                        WHERE id = ?
                        """, generated.subject(), generated.body(), factsJson, draftId);
            }
            activityService.recordForCurrentUser(founderId, OutreachActivityType.DRAFT_PREPARED,
                    "Individual founder email draft prepared.", OffsetDateTime.now(), "DRAFT_READY");
            return getById(draftId, profile.id(), currentUserService.requireUser().getId());
        });
    }

    private GeneratedEmail generateContent(ProfileResponse profile, DatabaseCandidate candidate) {
        UUID userId = currentUserService.requireUser().getId();
        List<ResumeTypes.ReviewField> resumeFacts = approvedResumeFacts(userId);
        MatchAssessment assessment = matchingEngine.score(profile, candidate);
        List<CandidateFact> candidateFacts = candidateFacts(profile, resumeFacts);
        List<PersonalizationPoint> points = findPersonalizationPoints(candidateFacts, candidate, assessment);
        CompanyContext companyContext = companyContext(candidate);
        String sender = cleanInline(safe(profile.displayName(), ""));
        String company = cleanInline(safe(candidate.companyName(), ""));
        String founder = cleanInline(safe(candidate.founderName(), ""));
        String greetingName = founder.isBlank() || founder.equalsIgnoreCase("Founder information unavailable")
                ? "" : founder.split("\\s+")[0];
        String greeting = greetingName.isBlank() ? "Hello," : "Hello " + greetingName + ",";
        String introduction = candidateIntroduction(sender, profile, candidateFacts);
        boolean limited = points.isEmpty();
        String body = limited
                ? limitedIntroduction(greeting, introduction, sender, company, candidate, companyContext)
                : personalizedIntroduction(greeting, introduction, sender, company, candidate, points, companyContext);

        List<String> factualBasis = new ArrayList<>();
        factualBasis.add("Draft generation: Template-generated, not AI-generated.");
        factualBasis.add("Personalization summary: " + (limited
                ? "Limited personalisation — insufficient shared evidence."
                : "The strongest source-backed candidate/founder overlaps from the matching assessment were used."));
        List<PersonalizationEvidence> panelEvidence = new ArrayList<>();
        for (PersonalizationPoint point : points) {
            panelEvidence.add(point.evidence());
            factualBasis.add("Personalization evidence: Candidate fact: " + point.evidence().candidateFact()
                    + " | Founder/company fact: " + point.evidence().founderCompanyFact()
                    + " | Relevance: " + point.evidence().relevance()
                    + " | Source: " + point.evidence().sourceUrl());
        }
        if (companyContext != null) {
            PersonalizationEvidence companyEvidence = new PersonalizationEvidence(
                    "No shared candidate fact used",
                    companyContext.displayFact(),
                    limited ? "Used only to describe the company's sourced product or business context; it does not establish a shared background."
                            : "Connects the outreach to the company's published product or business context.",
                    companyContext.sourceUrl(), "DIRECTLY_SUPPORTED");
            panelEvidence.add(companyEvidence);
            factualBasis.add("Company context: " + companyContext.displayFact()
                    + " | Source: " + companyContext.sourceUrl());
        }
        if (limited) {
            if (companyContext == null) {
                candidate.founderProfileFacts().stream()
                        .filter(fact -> hasSource(fact.sourceUrl()))
                        .findFirst()
                        .ifPresent(fact -> panelEvidence.add(new PersonalizationEvidence(
                                "No matching candidate fact found",
                                safe(fact.factType(), "founder fact") + ": " + shortFact(fact.value()),
                                "This founder fact is source-backed, but no candidate fact establishes a shared connection; it was not used as a commonality.",
                                fact.sourceUrl(), "DIRECTLY_SUPPORTED")));
            }
            factualBasis.add("Missing information: " + missingInformation(candidateFacts, candidate, companyContext));
            panelEvidence.add(new PersonalizationEvidence(
                    candidateFacts.isEmpty() ? "Candidate facts unavailable" : "No relevant candidate fact matched",
                    "No source-backed founder/company connection was available",
                    "A directly supported commonality could not be established from the saved profile and evidence.",
                    null, "UNAVAILABLE"));
        }
        return new GeneratedEmail(subjectLine(founder, company, companyContext), body, factualBasis,
                List.copyOf(panelEvidence), limited);
    }

    private static List<CandidateFact> candidateFacts(ProfileResponse profile,
                                                       List<ResumeTypes.ReviewField> resumeFacts) {
        List<CandidateFact> facts = new ArrayList<>();
        if (profile.educations() != null) profile.educations().stream().filter(education -> education != null)
                .forEach(education -> {
                    addCandidateFact(facts, "education", education.institutionName());
                    addCandidateFact(facts, "education", education.fieldOfStudy());
                    addCandidateFact(facts, "education", education.degree());
                });
        addCandidateFact(facts, "education", profile.institutionName());
        addCandidateFact(facts, "education", profile.fieldOfStudy());
        addCandidateFact(facts, "education", profile.degree());
        addCandidateFact(facts, "education", profile.legacyEducation());
        addCandidateFact(facts, "experience", profile.legacyExperience());
        if (profile.skills() != null) profile.skills().forEach(skill -> addCandidateFact(facts, "skill", skill));
        if (profile.interests() != null) profile.interests().forEach(interest -> addCandidateFact(facts, "interest", interest));
        if (profile.preferredRoles() != null) profile.preferredRoles().forEach(role -> addCandidateFact(facts, "role", role));
        if (profile.experiences() != null) profile.experiences().stream().filter(experience -> experience != null)
                .forEach(experience -> {
                    addCandidateFact(facts, "experience", experience.companyName());
                    addCandidateFact(facts, "experience", experience.roleTitle());
                    addCandidateFact(facts, "experience", experience.description());
                    addCandidateFact(facts, "experience", experience.technologies());
                });
        if (profile.projects() != null) profile.projects().stream().filter(project -> project != null)
                .forEach(project -> {
                    addCandidateFact(facts, "project", project.title());
                    addCandidateFact(facts, "project", project.description());
                    addCandidateFact(facts, "project", project.technologies());
                });
        for (ResumeTypes.ReviewField fact : resumeFacts) {
            if (fact == null || fact.value() == null || fact.value().isBlank()) continue;
            String path = fact.path();
            if (path.matches("^education\\[\\d+\\]\\.(institutionName|fieldOfStudy|degree)$")) addCandidateFact(facts, "education", fact.value());
            else if (path.matches("^experience\\[\\d+\\]\\.(companyName|roleTitle|description|technologies)$")) addCandidateFact(facts, "experience", fact.value());
            else if (path.matches("^skills\\[\\d+\\]$")) addCandidateFact(facts, "skill", fact.value());
            else if (path.matches("^projects\\[\\d+\\]\\.(title|description|technologies)$")) addCandidateFact(facts, "project", fact.value());
            else if (path.matches("^interests\\[\\d+\\]$")) addCandidateFact(facts, "interest", fact.value());
        }
        return List.copyOf(facts);
    }

    private static List<PersonalizationPoint> findPersonalizationPoints(
            List<CandidateFact> candidateFacts, DatabaseCandidate candidate, MatchAssessment assessment) {
        List<PersonalizationPoint> points = new ArrayList<>();
        for (MatchAssessment.DimensionScore dimension : assessment.dimensions()) {
            if (dimension.score() == 0) continue;
            for (String reason : dimension.supportingReasons()) {
                if (!reason.startsWith("Shared ")) continue;
                for (MatchAssessment.EvidenceLink evidence : dimension.evidence()) {
                    if (!hasSource(evidence.sourceUrl())) continue;
                    for (CandidateFact fact : candidateFacts) {
                        if (supportsPair(dimension.key(), fact, evidence.value())) {
                            addPersonalizationPoint(points, fact, evidence.factType(), evidence.value(),
                                    "The matching assessment identified this " + dimension.label().toLowerCase(Locale.ROOT)
                                            + " overlap between the candidate fact and sourced founder/company fact.",
                                    evidence.sourceUrl());
                        }
                    }
                }
            }
        }

        for (CandidateFact fact : candidateFacts) {
            for (DatabaseCandidate.FounderProfileFact founderFact : candidate.founderProfileFacts()) {
                if (hasSource(founderFact.sourceUrl()) && directFactCompatible(fact.kind(), founderFact.factType())
                        && containsWholePhrase(founderFact.value(), fact.value())) {
                    addPersonalizationPoint(points, fact, founderFact.factType(), founderFact.value(),
                            "Exact sourced overlap between the candidate fact and founder profile.", founderFact.sourceUrl());
                }
            }
            for (DatabaseCandidate.CompanyEvidence companyFact : candidate.companyEvidence()) {
                if (hasSource(companyFact.sourceUrl()) && directFactCompatible(fact.kind(), companyFact.factType())
                        && containsWholePhrase(companyFact.value(), fact.value())) {
                    addPersonalizationPoint(points, fact, companyFact.factType(), companyFact.value(),
                            "Exact sourced overlap between the candidate fact and company information.", companyFact.sourceUrl());
                }
            }
        }
        return points.stream().sorted(Comparator.comparingInt((PersonalizationPoint point) -> point.priority()))
                .limit(2).toList();
    }

    private static boolean directFactCompatible(String candidateKind, String founderFactType) {
        String factType = normalize(founderFactType);
        return switch (candidateKind) {
            case "education" -> factType.equals("education");
            case "experience" -> Set.of("previous_employer", "previous_role", "professional_background",
                    "professional_focus", "professional_expertise", "expertise", "founding_context")
                    .contains(factType);
            case "skill" -> Set.of("expertise", "skill", "skills", "professional_focus",
                    "professional_expertise", "company_product").contains(factType);
            case "role" -> Set.of("previous_role", "professional_background", "professional_focus",
                    "expertise", "professional_expertise").contains(factType);
            case "project" -> Set.of("previous_employer", "previous_role", "professional_background",
                    "professional_focus", "professional_expertise", "expertise", "company_product")
                    .contains(factType);
            case "interest" -> Set.of("professional_interest", "professional_interests", "interests",
                    "company_product").contains(factType);
            default -> false;
        };
    }

    private static void addPersonalizationPoint(List<PersonalizationPoint> points, CandidateFact candidateFact,
                                                String factType, String value, String reason, String sourceUrl) {
        String key = normalize(candidateFact.kind() + "|" + candidateFact.value() + "|" + value);
        if (points.stream().anyMatch(point -> point.key().equals(key))) return;
        String candidateLabel = candidateFact.kind() + ": " + candidateFact.value();
        String evidenceLabel = cleanInline(safe(factType, "founder/company fact")) + ": " + shortFact(value);
        String why = reason + " Candidate fact: " + candidateFact.value()
                + ". Sourced fact: " + shortFact(value) + ".";
        PersonalizationEvidence evidence = new PersonalizationEvidence(candidateLabel,
                evidenceLabel, why, sourceUrl, "DIRECTLY_SUPPORTED");
        points.add(new PersonalizationPoint(key, candidateFact.kind(), candidateFact.value(),
                factType, value, evidence, pointPriority(candidateFact.kind(), factType)));
    }

    private static boolean supportsPair(String dimensionKey, CandidateFact fact, String evidenceValue) {
        if (!hasText(evidenceValue) || !sharesMeaningfulTerm(fact.value(), evidenceValue)) return false;
        return switch (dimensionKey) {
            case "education" -> "education".equals(fact.kind());
            case "skillsExpertise" -> "skill".equals(fact.kind());
            case "relevantExperience" -> Set.of("experience", "project", "skill").contains(fact.kind());
            case "industryInterest" -> Set.of("interest", "skill", "project", "experience").contains(fact.kind());
            default -> false;
        };
    }

    private static boolean sharesMeaningfulTerm(String left, String right) {
        if (containsWholePhrase(left, right) || containsWholePhrase(right, left)) return true;
        Set<String> ignored = Set.of("and", "the", "with", "from", "for", "your", "their",
                "work", "role", "company", "founder", "professional", "experience", "product",
                "software", "technology", "engineering", "development", "interest", "expertise");
        Set<String> leftTerms = normalizedTerms(left);
        return normalizedTerms(right).stream().anyMatch(term -> leftTerms.contains(term) && !ignored.contains(term));
    }

    private static Set<String> normalizedTerms(String text) {
        Set<String> terms = new LinkedHashSet<>();
        for (String term : normalize(text).split("[^\\p{L}\\p{N}]+")) {
            if (term.length() >= 3 || term.equals("ai") || term.equals("ml")) terms.add(term);
        }
        return terms;
    }

    private static int pointPriority(String candidateKind, String founderFactType) {
        String type = normalize(founderFactType);
        if ("education".equals(candidateKind) && type.equals("education")) return 0;
        if ("experience".equals(candidateKind) && type.contains("previous_employer")) return 1;
        if ("skill".equals(candidateKind)) return 2;
        if ("experience".equals(candidateKind)) return 3;
        if ("project".equals(candidateKind)) return 4;
        if ("interest".equals(candidateKind)) return 5;
        return 6;
    }

    private static CompanyContext companyContext(DatabaseCandidate candidate) {
        return candidate.companyEvidence().stream()
                .filter(evidence -> hasSource(evidence.sourceUrl()) && hasText(evidence.value()))
                .sorted(Comparator.comparingInt(evidence ->
                        "company_product".equalsIgnoreCase(evidence.factType()) ? 0 : 1))
                .findFirst()
                .map(evidence -> new CompanyContext(evidence.factType(), shortFact(evidence.value()),
                        evidence.sourceUrl())).orElse(null);
    }

    private static String candidateIntroduction(String sender, ProfileResponse profile, List<CandidateFact> facts) {
        if (sender.isBlank()) return "";
        CandidateFact experience = facts.stream().filter(fact -> "experience".equals(fact.kind())).findFirst().orElse(null);
        CandidateFact project = facts.stream().filter(fact -> "project".equals(fact.kind())).findFirst().orElse(null);
        CandidateFact education = facts.stream().filter(fact -> "education".equals(fact.kind())).findFirst().orElse(null);
        List<String> skills = facts.stream().filter(fact -> "skill".equals(fact.kind()))
                .map(fact -> fact.value()).distinct().limit(2).toList();
        if (experience != null) return "I'm " + sender + ", and my experience includes " + shortEmailFact(experience.value()) + ".";
        if (project != null) return "I'm " + sender + "; one project I've worked on is " + shortEmailFact(project.value()) + ".";
        if (education != null) return "I'm " + sender + ", with an education background that includes " + shortEmailFact(education.value()) + ".";
        if (!skills.isEmpty()) return "I'm " + sender + ", and my background includes " + String.join(" and ", skills) + ".";
        if (profile.preferredRoles() != null && !profile.preferredRoles().isEmpty()) {
            return "I'm " + sender + ", and I'm exploring roles in " + shortEmailFact(profile.preferredRoles().get(0)) + ".";
        }
        if (profile.interests() != null && !profile.interests().isEmpty()) {
            return "I'm " + sender + ", and I'm exploring " + profile.interests().get(0) + ".";
        }
        return "I'm " + sender + ".";
    }

    private static String personalizedIntroduction(String greeting, String introduction, String sender,
                                                   String company, DatabaseCandidate candidate,
                                                   List<PersonalizationPoint> points, CompanyContext context) {
        List<String> sentences = points.stream().map(EmailDraftService::pointSentence).toList();
        String roleOrWork = hasText(candidate.founderRole()) ? candidate.founderRole() : "the work";
        String companySentence = context == null
                ? "I'd value learning more about " + company + " and your work as " + roleOrWork + "."
                : "I'm interested in " + company + " because its published information describes "
                + shortEmailFact(context.value()) + "; I'd like to understand how you approach that work in practice.";
        String topic = context == null ? shortEmailFact(safe(points.get(0).founderFactValue(), "your work"))
                : shortEmailFact(context.value());
        return greeting + "\n\n" + (introduction.isBlank() ? "" : introduction + "\n\n")
                + String.join(" ", sentences) + "\n\n" + companySentence
                + "\n\nWould you be open to a 15-minute conversation about " + topic
                + " and your experience building at " + company
                + "? I'd value your perspective, and I understand if your schedule is full. I'm reaching out to learn about your work, not to assume you're hiring."
                + (sender.isBlank() ? "" : "\n\nBest,\n" + sender);
    }

    private static String pointSentence(PersonalizationPoint point) {
        String founderValue = shortEmailFact(point.founderFactValue());
        String candidateValue = shortEmailFact(point.candidateFactValue());
        return switch (point.candidateKind()) {
            case "education" -> "I noticed your background includes " + founderValue
                    + "; " + candidateValue + " is also part of my education.";
            case "experience" -> "Your background mentions " + founderValue
                    + ", and my experience also includes " + candidateValue + ".";
            case "skill" -> "Your background highlights " + founderValue
                    + ", which connects with my background in " + candidateValue + ".";
            default -> "Your work mentions " + founderValue + "; my "
                    + point.candidateKind() + " work includes " + candidateValue
                    + ", giving me a specific point of connection.";
        };
    }

    private static String limitedIntroduction(String greeting, String introduction, String sender,
                                              String company, DatabaseCandidate candidate, CompanyContext context) {
        String role = hasText(candidate.founderRole()) ? candidate.founderRole() : "founder";
        String contextSentence = context == null
                ? "I'm interested in learning about the work you're doing at " + company + "."
                : "I'm interested in " + company + " because its published information describes "
                + shortEmailFact(context.value()) + ".";
        String topic = context == null ? "your work at " + company : shortEmailFact(context.value());
        return greeting + "\n\n" + (introduction.isBlank() ? "" : introduction + " ")
                + contextSentence
                + "\n\nWould you be open to a short 15-minute conversation about " + topic
                + " and your perspective as " + shortEmailFact(role) + "? I'm hoping to learn about your work, not assuming there is a role available."
                + (sender.isBlank() ? "" : "\n\nBest,\n" + sender);
    }

    private static String subjectLine(String founder, String company, CompanyContext context) {
        String founderPart = founder.isBlank() || founder.equalsIgnoreCase("Founder information unavailable")
                ? "A question for " + company : founder;
        String topic = context == null ? "your work at " + company : context.value();
        return shortFact(founderPart + " — " + topic);
    }

    private static String missingInformation(List<CandidateFact> facts, DatabaseCandidate candidate,
                                             CompanyContext context) {
        List<String> missing = new ArrayList<>();
        if (facts.isEmpty()) missing.add("Add candidate education, experience, skills, projects, or interests to the saved profile.");
        if (candidate.founderProfileFacts().isEmpty()) missing.add("Add source-backed founder education, work history, or expertise.");
        else missing.add("More source-backed founder education, work history, or expertise may reveal a genuine overlap.");
        if (context == null) missing.add("A source-backed company product or business description would make the introduction more specific.");
        return String.join(" ", missing);
    }

    private static void addCandidateFact(List<CandidateFact> facts, String kind, String value) {
        if (!hasText(value)) return;
        String cleaned = cleanInline(value);
        if (cleaned.length() < 2 || facts.stream().anyMatch(fact ->
                fact.kind().equals(kind) && normalize(fact.value()).equals(normalize(cleaned)))) return;
        facts.add(new CandidateFact(kind, cleaned));
    }

    private static boolean hasSource(String sourceUrl) {
        return sourceUrl != null && !sourceUrl.isBlank();
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static String shortFact(String value) {
        String cleaned = cleanInline(value);
        return cleaned.length() <= 180 ? cleaned : cleaned.substring(0, 177) + "...";
    }

    private static String shortEmailFact(String value) {
        String[] words = cleanInline(value).split("\\s+");
        return words.length <= 10 ? String.join(" ", words)
                : String.join(" ", java.util.Arrays.copyOf(words, 10)) + "...";
    }

    private static boolean containsWholePhrase(String text, String phrase) {
        if (text == null || phrase == null || phrase.isBlank()) return false;
        return Pattern.compile("(?iu)(?<![\\p{L}\\p{N}])" + Pattern.quote(phrase.trim())
                + "(?![\\p{L}\\p{N}])").matcher(text).find();
    }

    private static String cleanInline(String value) {
        return value == null ? "" : value.replaceAll("[\\r\\n\\t]+", " ").trim();
    }

    private static String normalize(String value) {
        return value == null ? "" : value.replaceAll("\\s+", " ").trim().toLowerCase(Locale.ROOT);
    }

    private List<ResumeTypes.ReviewField> approvedResumeFacts(UUID userId) {
        List<String> stored = jdbc.query("""
                SELECT (approved_json->'approvedFields')::text
                FROM user_resume
                WHERE user_id=? AND review_status='APPROVED' AND approved_json IS NOT NULL
                  AND jsonb_typeof(approved_json->'approvedFields')='array'
                ORDER BY approved_at DESC LIMIT 1
                """, (rs, row) -> rs.getString(1), userId);
        if (stored.isEmpty() || stored.get(0) == null || stored.get(0).isBlank()) return List.of();
        try {
            return objectMapper.readValue(stored.get(0), new TypeReference<>() {});
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Could not decode the approved resume facts.", ex);
        }
    }

    private record CandidateFact(String kind, String value) {}
    private record CompanyContext(String factType, String value, String sourceUrl) {
        String displayFact() { return "Company " + safe(factType, "context") + ": " + value; }
    }
    private record PersonalizationPoint(String key, String candidateKind, String candidateFactValue,
                                        String founderFactType, String founderFactValue,
                                        PersonalizationEvidence evidence, int priority) {}
    private record StoredPersonalization(List<String> factualBasis,
                                        List<PersonalizationEvidence> personalizationEvidence) {}
    public record PersonalizationEvidence(String candidateFact, String founderCompanyFact,
                                          String relevance, String sourceUrl, String supportStatus) {}
    public record GeneratedEmail(String subject, String body, List<String> factualBasis,
                                 List<PersonalizationEvidence> personalizationEvidence,
                                 boolean limitedPersonalization) {}

    @Transactional
    public EmailDraftResponse update(UUID draftId, EmailDraftUpdateRequest request) {
        EmailDraftResponse existing = get(draftId);
        DatabaseCandidate candidate = candidateService.get(existing.founderId());
        int updated = jdbc.update("""
                UPDATE email_draft SET subject = ?, body = ?, reviewed_at = NULL, updated_at = now()
                WHERE id = ? AND candidate_profile_id = ?
                """, request.subject().trim(), request.body().trim(), draftId, requireProfile().id());
        if (updated == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Draft was not found.");
        if (!"REJECTED".equalsIgnoreCase(candidate.recordStatus())) {
            activityService.recordForCurrentUser(existing.founderId(), OutreachActivityType.DRAFT_EDITED,
                    "Individual founder email draft edits saved.", OffsetDateTime.now(), "DRAFT_READY");
        }
        return get(draftId);
    }

    @Transactional
    public EmailDraftResponse regenerate(UUID draftId) {
        EmailDraftResponse existing = get(draftId);
        ProfileResponse profile = requireProfile();
        DatabaseCandidate candidate = candidateService.get(existing.founderId());
        GeneratedEmail generated = generateContent(profile, candidate);
        String factsJson = writeJson(new StoredPersonalization(
                generated.factualBasis(), generated.personalizationEvidence()));
        jdbc.update("""
                UPDATE email_draft SET subject = ?, body = ?, factual_basis = ?::jsonb,
                    reviewed_at = NULL, updated_at = now()
                WHERE id = ? AND candidate_profile_id = ?
                """, generated.subject(), generated.body(), factsJson, draftId, profile.id());
        activityService.recordForCurrentUser(existing.founderId(), OutreachActivityType.DRAFT_PREPARED,
                "Individual founder email draft regenerated.", OffsetDateTime.now(), "DRAFT_READY");
        return get(draftId);
    }

    @Transactional
    public EmailDraftResponse approve(UUID draftId) {
        EmailDraftResponse existing = get(draftId);
        int updated = jdbc.update("""
                UPDATE email_draft SET reviewed_at = now()
                WHERE id = ? AND candidate_profile_id = ?
                """, draftId, requireProfile().id());
        if (updated == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Draft was not found.");
        activityService.recordForCurrentUser(existing.founderId(), OutreachActivityType.EMAIL_REVIEWED,
                "Draft explicitly reviewed and approved for sending.", OffsetDateTime.now(), "DRAFT_READY");
        return get(draftId);
    }

    @Transactional
    public void delete(UUID draftId) {
        ProfileResponse profile = requireProfile();
        UUID userId = currentUserService.requireUser().getId();
        EmailDraftResponse draft = getById(draftId, profile.id(), userId);
        Integer historyCount = jdbc.queryForObject("""
                SELECT count(*) FROM email_send_attempt
                WHERE email_draft_id = ?
                """, Integer.class, draftId);
        if (Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT d.test_sent_at IS NOT NULL
                FROM email_draft d
                WHERE d.id = ? AND d.deleted_at IS NULL
                """, Boolean.class, draftId)) || historyCount != null && historyCount > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Submitted or sent drafts cannot be deleted because their email history must be preserved.");
        }
        int updated = jdbc.update("""
                UPDATE email_draft
                SET deleted_at = now(), updated_at = now()
                WHERE id = ? AND candidate_profile_id = ? AND deleted_at IS NULL
                """, draftId, profile.id());
        if (updated != 1) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Draft was not found.");
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public SendResult sendFounderEmail(UUID draftId, boolean createNewAttempt, boolean attachResume) {
        AppUser user = currentUserService.requireUser();
        ProfileResponse profile = requireProfile();
        SendReservation reservation;
        try {
            reservation = transactionTemplate.execute(status ->
                    reserveFounderSend(user.getId(), profile.id(), draftId, createNewAttempt, attachResume));
        } catch (DataIntegrityViolationException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "A message to this founder is already being submitted.");
        }
        if (reservation == null) throw new IllegalStateException("Could not reserve the founder email send.");
        if (reservation.result() != null) return reservation.result();

        SendContext context = reservation.context();
        try {
            testEmailConfigurationService.requireFounderSendConfigured();
            sendMessage(context);
        } catch (ApiException exception) {
            finishAttempt(context.attemptId(), "FAILED", "EMAIL_CONFIGURATION_MISSING");
            throw exception;
        } catch (ResponseStatusException exception) {
            finishAttempt(context.attemptId(), "FAILED", "RESUME_ATTACHMENT_UNAVAILABLE");
            throw exception;
        } catch (MailAuthenticationException | MailPreparationException exception) {
            OffsetDateTime failedAt = OffsetDateTime.now(ZoneOffset.UTC);
            finishAttempt(context.attemptId(), "FAILED", "SMTP_SUBMISSION_FAILED");
            return result(context, "FAILED",
                    "The email could not be submitted. Check the email service configuration.", failedAt);
        } catch (RuntimeException exception) {
            OffsetDateTime unknownAt = OffsetDateTime.now(ZoneOffset.UTC);
            finishAttempt(context.attemptId(), "UNKNOWN", "SMTP_SUBMISSION_UNKNOWN");
            return result(context, "UNKNOWN",
                    "The SMTP submission outcome is unknown. Do not retry automatically.", unknownAt);
        }

        OffsetDateTime acceptedAt = OffsetDateTime.now(ZoneOffset.UTC);
        try {
            recordAcceptedSend(context, acceptedAt);
            return result(context, "SMTP_ACCEPTED",
                    "SMTP accepted the message. Final delivery is not confirmed.", acceptedAt);
        } catch (RuntimeException exception) {
            finishAttempt(context.attemptId(), "UNKNOWN", "SEND_RESULT_PERSISTENCE_UNKNOWN");
            return result(context, "UNKNOWN",
                    "SMTP accepted the message, but its final status could not be recorded. Do not retry automatically.",
                    acceptedAt);
        }
    }

    private SendReservation reserveFounderSend(UUID userId, UUID profileId, UUID draftId,
                                                boolean createNewAttempt, boolean attachResume) {
        List<DraftSendData> rows = jdbc.query("""
                SELECT d.id, d.founder_id, d.subject, d.body,
                       CASE WHEN f.identity_status IN ('NEEDS_REVIEW', 'UNRESOLVED', 'NON_PERSON')
                            THEN 'Founder information unavailable' ELSE f.full_name END founder_name,
                       s.name company_name, f.email, f.email_source, f.email_status,
                       f.identity_status, f.record_status
                FROM email_draft d
                JOIN candidate_profile cp ON cp.id = d.candidate_profile_id
                JOIN founder f ON f.id = d.founder_id
                JOIN startup s ON s.id = f.startup_id
                WHERE d.id = ? AND d.candidate_profile_id = ? AND cp.user_id = ?
                  AND d.deleted_at IS NULL
                  AND (s.owner_user_id = ? OR s.owner_user_id IS NULL)
                FOR UPDATE OF d, f
                """, (rs, row) -> new DraftSendData(
                rs.getObject("id", UUID.class), rs.getObject("founder_id", UUID.class),
                rs.getString("founder_name"), rs.getString("company_name"),
                rs.getString("subject"), rs.getString("body"),
                rs.getString("email"), rs.getString("email_source"), rs.getString("email_status"),
                rs.getString("identity_status"), rs.getString("record_status")),
                draftId, profileId, userId, userId);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Draft was not found.");

        DraftSendData draft = rows.get(0);
        FounderRecipient intendedRecipient = resolveFounderRecipient(draft);
        String intendedRecipientEmail = intendedRecipient == null ? null : intendedRecipient.email();
        if (draft.subject() == null || draft.subject().isBlank()
                || draft.body() == null || draft.body().isBlank()) {
            return skipped(draft, intendedRecipient, "Add a subject and email body before sending.");
        }
        testEmailConfigurationService.requireFounderSendConfigured();
        String testRecipient = testEmailConfigurationService.requireOutreachTestRecipient();
        FounderRecipient testRecipientResolved = new FounderRecipient(
                testRecipient, null, "TEST_INBOX", true, null);

        List<PriorAttempt> previousAttempts = jdbc.query("""
                SELECT id, status, started_at
                FROM email_send_attempt
                WHERE candidate_profile_id = ? AND founder_id = ?
                ORDER BY started_at DESC, id DESC
                FOR UPDATE
                """, (rs, row) -> new PriorAttempt(rs.getObject("id", UUID.class),
                rs.getString("status"), rs.getObject("started_at", OffsetDateTime.class)),
                profileId, draft.founderId());
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        boolean hasAcceptedOrUnknown = previousAttempts.stream().anyMatch(attempt ->
                "SMTP_ACCEPTED".equals(attempt.status()) || "UNKNOWN".equals(attempt.status()));
        PriorAttempt pendingAttempt = previousAttempts.stream()
                .filter(attempt -> "SENDING".equals(attempt.status())).findFirst().orElse(null);
        if (pendingAttempt != null) {
            boolean stale = pendingAttempt.startedAt().isBefore(now.minusMinutes(30));
            if (!createNewAttempt || !stale) {
                return skipped(draft, testRecipientResolved,
                        stale ? "A previous submission is unresolved. Explicitly confirm a new send attempt."
                                : "A message to this founder is already being submitted.");
            }
            finishAttempt(pendingAttempt.id(), "UNKNOWN", "SEND_ATTEMPT_EXPIRED");
            hasAcceptedOrUnknown = true;
        }
        if (hasAcceptedOrUnknown && !createNewAttempt) {
            return skipped(draft, testRecipientResolved,
                    "A previous send was accepted or has an unknown outcome. Confirm a new send attempt to continue.");
        }

        UUID attemptId = jdbc.queryForObject("""
                INSERT INTO email_send_attempt(
                    email_draft_id, candidate_profile_id, founder_id, user_id,
                    recipient_email, intended_recipient_email, delivery_type,
                    status, started_at)
                VALUES (?, ?, ?, ?, ?, ?, 'TEST_REDIRECTED', 'SENDING', ?)
                RETURNING id
                """, UUID.class, draft.id(), profileId, draft.founderId(), userId,
                testRecipient, intendedRecipientEmail, now);
        return new SendReservation(
                new SendContext(draft.id(), draft.founderId(), draft.founderName(),
                        draft.companyName(), draft.subject(), draft.body(), testRecipientResolved,
                        intendedRecipientEmail, attachResume, attemptId),
                null);
    }

    private FounderRecipient resolveFounderRecipient(DraftSendData draft) {
        List<FounderContact> contacts = jdbc.query("""
                SELECT email, source_url, verification_status
                FROM contact_record
                WHERE founder_id = ? AND owner_type = 'FOUNDER'
                ORDER BY CASE verification_status
                    WHEN 'VERIFIED' THEN 0
                    WHEN 'DOMAIN_CHECKED' THEN 1
                    WHEN 'FOUND_UNVERIFIED' THEN 2
                    ELSE 3
                END, discovered_at DESC
                """, (rs, row) -> new FounderContact(
                rs.getString("email"), rs.getString("source_url"),
                rs.getString("verification_status")), draft.founderId());
        return resolveFounderRecipient(draft, contacts);
    }

    private void sendMessage(SendContext context) {
        String from = environment.getProperty("spring.mail.username", "").trim();
        if (!context.attachResume()) {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setTo(context.recipient().email());
            message.setSubject("[FounderReach Test] " + context.subject().trim());
            message.setText(context.body().trim());
            if (!from.isBlank()) message.setFrom(from);
            mailSender.send(message);
            return;
        }

        ResumeAttachment resume = loadSavedResume();
        String configuredDir = environment.getProperty("RESUME_STORAGE_DIR",
                environment.getProperty("resume.storage-dir", ""));
        Path dir = configuredDir.isBlank()
                ? Path.of(System.getProperty("java.io.tmpdir"), "founderreach-resumes")
                : Path.of(configuredDir);
        Path file = dir.resolve(resume.storedFilename());
        if (!Files.isRegularFile(file) || !Files.isReadable(file)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                    "The saved resume file is unavailable. Remove the attachment option and try again.");
        }
        MimeMessage mimeMessage = mailSender.createMimeMessage();
        try {
            MimeMessageHelper helper = new MimeMessageHelper(mimeMessage, true);
            helper.setTo(context.recipient().email());
            helper.setSubject("[FounderReach Test] " + context.subject().trim());
            helper.setText(context.body().trim());
            if (!from.isBlank()) helper.setFrom(from);
            helper.addAttachment(resume.originalFilename(),
                    new FileSystemResource(file), resume.mimeType());
            mailSender.send(mimeMessage);
        } catch (jakarta.mail.MessagingException ex) {
            throw new MailPreparationException("Could not prepare the test email.", ex);
        }
    }

    private ResumeAttachment loadSavedResume() {
        UUID userId = currentUserService.requireUser().getId();
        List<ResumeAttachment> resumes = jdbc.query("""
                SELECT original_filename, stored_filename, mime_type
                FROM user_resume
                WHERE user_id=? ORDER BY created_at DESC LIMIT 1
                """, (rs, row) -> new ResumeAttachment(
                rs.getString(1), rs.getString(2), rs.getString(3)), userId);
        if (resumes.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "No saved resume is available to attach.");
        }
        return resumes.get(0);
    }

    private void recordAcceptedSend(SendContext context, OffsetDateTime acceptedAt) {
        transactionTemplate.execute(status -> {
            int updated = jdbc.update("""
                    UPDATE email_send_attempt
                    SET status = 'SMTP_ACCEPTED', completed_at = ?, failure_code = NULL
                    WHERE id = ? AND status = 'SENDING'
                    """, acceptedAt, context.attemptId());
            if (updated != 1) throw new IllegalStateException("The send attempt state could not be recorded.");
            activityService.ensureOutreachForCurrentUser(context.founderId(), "DRAFT_READY");
            activityService.recordForCurrentUser(context.founderId(),
                    OutreachActivityType.TEST_REDIRECTED_DELIVERY,
                    "SMTP accepted a test/redirected delivery to " + context.recipient().email()
                            + "; intended founder recipient: "
                            + (context.intendedRecipientEmail() == null
                                ? "not available" : context.intendedRecipientEmail())
                            + ". The founder was not contacted and final delivery is unconfirmed.",
                    acceptedAt, "DRAFT_READY");
            return null;
        });
    }

    private void finishAttempt(UUID attemptId, String status, String failureCode) {
        jdbc.update("""
                UPDATE email_send_attempt
                SET status = ?, completed_at = now(), failure_code = ?
                WHERE id = ? AND status = 'SENDING'
                """, status, failureCode, attemptId);
    }

    private static SendReservation skipped(DraftSendData draft, FounderRecipient recipient, String message) {
        return new SendReservation(null, new SendResult(draft.id(), draft.founderId(),
                draft.founderName(), draft.companyName(),
                recipient == null ? null : recipient.email(),
                "SKIPPED", message, null,
                recipient == null ? draft.email() : draft.email()));
    }

    private static SendResult result(SendContext context, String status, String message,
                                     OffsetDateTime submittedAt) {
        return new SendResult(context.draftId(), context.founderId(), context.founderName(),
                context.companyName(), context.recipient().email(), status, message, submittedAt,
                context.intendedRecipientEmail());
    }

    private static boolean isSendableAddress(String email, String sourceUrl, String status) {
        return isValidEmail(email) && isPublicHttpUrl(sourceUrl) && !isBlockedEmailStatus(status);
    }

    private static boolean isValidEmail(String email) {
        if (email == null || email.isBlank()) return false;
        String candidate = email.trim();
        try {
            InternetAddress address = new InternetAddress(candidate);
            address.validate();
            return candidate.equals(address.getAddress());
        } catch (AddressException exception) {
            return false;
        }
    }

    private static boolean isPublicHttpUrl(String value) {
        if (value == null || value.isBlank()) return false;
        try {
            URI uri = URI.create(value.trim());
            return ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    && uri.getHost() != null && uri.getUserInfo() == null;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private static boolean isBlockedEmailStatus(String status) {
        if (status == null || status.isBlank()) return false;
        return Set.of("BOUNCED", "NOT_FOUND", "NOT_RESEARCHED", "RESEARCH_FAILED", "RESEARCHING")
                .contains(status.trim().toUpperCase(Locale.ROOT));
    }

    private static boolean isUnresolvedIdentity(String identityStatus) {
        return Set.of("NEEDS_REVIEW", "UNRESOLVED", "NON_PERSON")
                .contains(identityStatus == null ? "" : identityStatus.toUpperCase(Locale.ROOT));
    }

    private EmailDraftResponse getById(UUID draftId, UUID profileId, UUID userId) {
        List<EmailDraftResponse> drafts = jdbc.query(DRAFT_SELECT + """
                WHERE d.id = ? AND d.candidate_profile_id = ?
                  AND d.deleted_at IS NULL
                  AND (s.owner_user_id = ? OR s.owner_user_id IS NULL)
                """, (rs, row) -> map(rs), draftId, profileId, userId);
        if (drafts.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Draft was not found.");
        return drafts.get(0);
    }

    private EmailDraftResponse map(java.sql.ResultSet rs) throws java.sql.SQLException {
        List<String> facts;
        List<PersonalizationEvidence> evidence;
        try {
            JsonNode stored = objectMapper.readTree(rs.getString("factual_basis"));
            if (stored == null || stored.isNull()) {
                facts = List.of();
                evidence = List.of();
            } else if (stored.isArray()) {
                facts = objectMapper.convertValue(stored, new TypeReference<>() {});
                evidence = List.of();
            } else {
                facts = objectMapper.convertValue(stored.path("factualBasis"), new TypeReference<>() {});
                JsonNode evidenceNode = stored.path("personalizationEvidence");
                evidence = evidenceNode.isArray()
                        ? objectMapper.convertValue(evidenceNode, new TypeReference<>() {}) : List.of();
            }
        }
        catch (JsonProcessingException ex) {
            throw new IllegalStateException("Could not decode saved email personalization evidence.", ex);
        }
        String summary = facts.stream().filter(fact -> fact.startsWith("Personalization summary: "))
                .map(fact -> fact.substring("Personalization summary: ".length())).findFirst().orElse("");
        List<String> warnings = facts.stream().filter(fact -> fact.startsWith("Missing information: "))
                .map(fact -> fact.substring("Missing information: ".length())).toList();
        UUID founderId = rs.getObject("founder_id", UUID.class);
        List<FounderContact> contacts = jdbc.query("""
                SELECT email, source_url, verification_status
                FROM contact_record WHERE founder_id = ? AND owner_type = 'FOUNDER'
                ORDER BY CASE verification_status
                    WHEN 'VERIFIED' THEN 0
                    WHEN 'DOMAIN_CHECKED' THEN 1
                    WHEN 'FOUND_UNVERIFIED' THEN 2
                    ELSE 3
                END, discovered_at DESC
                """, (contactRs, row) -> new FounderContact(
                contactRs.getString("email"), contactRs.getString("source_url"),
                contactRs.getString("verification_status")), founderId);
        DraftSendData draftData = new DraftSendData(
                rs.getObject("id", UUID.class), founderId, rs.getString("founder_name"),
                rs.getString("company_name"), rs.getString("subject"), rs.getString("body"),
                rs.getString("founder_email"), rs.getString("email_source"),
                rs.getString("email_status"), rs.getString("identity_status"),
                rs.getString("record_status"));
        FounderRecipient recipient = resolveFounderRecipient(draftData, contacts);
        String testSendStatus = rs.getString("test_send_status");
        if ("SENT".equals(testSendStatus)) testSendStatus = "SMTP_ACCEPTED";
        return new EmailDraftResponse(rs.getObject("id", UUID.class), founderId,
                rs.getString("company_name"), rs.getString("founder_name"), rs.getString("subject"),
                rs.getString("body"), facts, recipient.email(), recipient.sourceUrl(), recipient.status(),
                recipient.sendable(), recipient.message(),
                rs.getObject("legacy_campaign_draft_id", UUID.class), rs.getString("legacy_campaign_name"),
                rs.getString("legacy_campaign_status"), rs.getObject("reviewed_at", OffsetDateTime.class),
                rs.getBoolean("send_requires_confirmation"),
                rs.getString("last_send_status"), rs.getString("last_send_recipient"),
                rs.getObject("last_send_started_at", OffsetDateTime.class),
                rs.getObject("last_send_completed_at", OffsetDateTime.class),
                rs.getObject("updated_at", java.time.OffsetDateTime.class),
                rs.getString("test_recipient"), rs.getObject("test_sent_at", java.time.OffsetDateTime.class),
                testSendStatus, summary, warnings, evidence,
                summary.startsWith("Limited personalisation"));
    }

    private FounderRecipient resolveFounderRecipient(DraftSendData draft, List<FounderContact> contacts) {
        if ("REJECTED".equalsIgnoreCase(draft.recordStatus())) {
            return new FounderRecipient(draft.email(), draft.emailSource(), draft.emailStatus(), false,
                    "This founder record was rejected and cannot receive email.");
        }
        if (isUnresolvedIdentity(draft.identityStatus())) {
            return new FounderRecipient(draft.email(), draft.emailSource(), draft.emailStatus(), false,
                    "Founder identity needs source review before sending.");
        }
        if (isSendableAddress(draft.email(), draft.emailSource(), draft.emailStatus())) {
            return new FounderRecipient(draft.email().trim(), draft.emailSource(),
                    draft.emailStatus(), true, "Ready to send.");
        }
        for (FounderContact contact : contacts) {
            if (isSendableAddress(contact.email(), contact.sourceUrl(), contact.status())) {
                return new FounderRecipient(contact.email().trim(), contact.sourceUrl(),
                        contact.status(), true, "Ready to send.");
            }
        }
        String displayEmail = draft.email();
        String displaySource = draft.emailSource();
        String displayStatus = draft.emailStatus();
        if (displayEmail == null || displayEmail.isBlank()) {
            FounderContact firstContact = contacts.isEmpty() ? null : contacts.get(0);
            if (firstContact != null) {
                displayEmail = firstContact.email();
                displaySource = firstContact.sourceUrl();
                displayStatus = firstContact.status();
            }
        }
        String message = displayEmail == null || displayEmail.isBlank()
                ? "No published founder email available."
                : !isValidEmail(displayEmail)
                    ? "The stored founder email address is invalid."
                    : !isPublicHttpUrl(displaySource)
                        ? "The stored founder email has no valid public source."
                        : isBlockedEmailStatus(displayStatus)
                            ? "The stored founder email is not eligible for sending."
                            : "No valid source-backed founder email is available.";
        return new FounderRecipient(displayEmail, displaySource, displayStatus, false, message);
    }

    private ProfileResponse requireProfile() {
        ProfileResponse profile = profileService.getProfile();
        if (profile == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Build and save your profile first.");
        return profile;
    }

    private static String safe(String value, String fallback) { return value == null || value.isBlank() ? fallback : value; }

    private String writeJson(Object value) {
        try { return objectMapper.writeValueAsString(value); }
        catch (JsonProcessingException ex) { throw new IllegalStateException("Could not encode factual basis", ex); }
    }

    private record DraftSendData(UUID id, UUID founderId, String founderName, String companyName,
                                 String subject, String body, String email, String emailSource,
                                 String emailStatus, String identityStatus, String recordStatus) {}
    private record FounderContact(String email, String sourceUrl, String status) {}
    private record FounderRecipient(String email, String sourceUrl, String status,
                                    boolean sendable, String message) {}
    private record PriorAttempt(UUID id, String status, OffsetDateTime startedAt) {}
    private record SendContext(UUID draftId, UUID founderId, String founderName, String companyName,
                               String subject, String body, FounderRecipient recipient,
                               String intendedRecipientEmail, boolean attachResume, UUID attemptId) {}
    private record SendReservation(SendContext context, SendResult result) {}
    private record ResumeAttachment(String originalFilename, String storedFilename, String mimeType) {}
}
