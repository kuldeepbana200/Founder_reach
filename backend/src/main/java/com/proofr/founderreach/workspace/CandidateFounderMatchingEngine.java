package com.proofr.founderreach.workspace;

import com.proofr.founderreach.profile.EducationRequest;
import com.proofr.founderreach.profile.ProfileResponse;
import com.proofr.founderreach.profile.ProjectRequest;
import com.proofr.founderreach.profile.WorkExperienceRequest;
import com.proofr.founderreach.workspace.DatabaseCandidate.CompanyEvidence;
import com.proofr.founderreach.workspace.DatabaseCandidate.FounderProfileFact;
import com.proofr.founderreach.workspace.MatchAssessment.DimensionScore;
import com.proofr.founderreach.workspace.MatchAssessment.EvidenceCoverage;
import com.proofr.founderreach.workspace.MatchAssessment.EvidenceLink;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.stereotype.Component;

@Component
public class CandidateFounderMatchingEngine {
    private static final int INDUSTRY_MAX = 30;
    private static final int SKILLS_MAX = 30;
    private static final int EXPERIENCE_MAX = 20;
    private static final int EDUCATION_MAX = 10;
    private static final int LOCATION_MAX = 10;
    private static final int TOTAL_DIMENSIONS = 5;

    private static final Set<String> SKILL_GENERIC_TERMS = Set.of(
            "communication", "leadership", "problem solving", "presentation skills",
            "teamwork", "software", "technology", "engineering", "management",
            "development", "product", "work");
    private static final Set<String> EXPERIENCE_FACT_TYPES = Set.of(
            "previous_employer", "previous_role", "previous_company_founded",
            "professional_background", "professional_focus", "professional_expertise",
            "founding_context", "expertise");
    private static final Set<String> EXPERTISE_FACT_TYPES = Set.of(
            "professional_focus", "professional_expertise", "expertise", "skill", "skills");
    private static final Set<String> INTEREST_FACT_TYPES = Set.of(
            "professional_interest", "professional_interests", "interests");

    private static final List<CategoryAlias> CATEGORY_ALIASES = List.of(
            new CategoryAlias("artificial intelligence", "artificial_intelligence", "Artificial intelligence"),
            new CategoryAlias("generative ai", "artificial_intelligence", "Artificial intelligence"),
            new CategoryAlias("ai agent infrastructure", "artificial_intelligence", "Artificial intelligence"),
            new CategoryAlias("ai infrastructure", "artificial_intelligence", "Artificial intelligence"),
            new CategoryAlias("ai app building", "artificial_intelligence", "Artificial intelligence"),
            new CategoryAlias("foundational ai", "artificial_intelligence", "Artificial intelligence"),
            new CategoryAlias("indian language ai", "artificial_intelligence", "Artificial intelligence"),
            new CategoryAlias("voice ai", "artificial_intelligence", "Artificial intelligence"),
            new CategoryAlias("machine learning", "artificial_intelligence", "Artificial intelligence"),
            new CategoryAlias("mlops", "artificial_intelligence", "Artificial intelligence"),
            new CategoryAlias("ai context layer", "artificial_intelligence", "Artificial intelligence"),
            new CategoryAlias("developer tools", "developer_tooling", "Developer tooling"),
            new CategoryAlias("developer tooling", "developer_tooling", "Developer tooling"),
            new CategoryAlias("internal developer tools", "developer_tooling", "Developer tooling"),
            new CategoryAlias("devtools", "developer_tooling", "Developer tooling"),
            new CategoryAlias("autonomous coding agents", "developer_tooling", "Developer tooling"),
            new CategoryAlias("coding agents", "developer_tooling", "Developer tooling"),
            new CategoryAlias("software development tools", "developer_tooling", "Developer tooling"),
            new CategoryAlias("saas", "software_as_a_service", "SaaS"),
            new CategoryAlias("software as a service", "software_as_a_service", "SaaS"),
            new CategoryAlias("enterprise software", "enterprise_software", "Enterprise software"),
            new CategoryAlias("it management software", "enterprise_software", "Enterprise software"),
            new CategoryAlias("fintech", "financial_services", "Financial technology"),
            new CategoryAlias("financial technology", "financial_services", "Financial technology"),
            new CategoryAlias("payment infrastructure", "financial_services", "Financial technology"),
            new CategoryAlias("payments", "financial_services", "Financial technology"),
            new CategoryAlias("insurance", "insurance", "Insurance"),
            new CategoryAlias("insurtech", "insurance", "Insurance"),
            new CategoryAlias("health insurance", "insurance", "Insurance"),
            new CategoryAlias("healthtech", "healthcare", "Healthcare"),
            new CategoryAlias("health technology", "healthcare", "Healthcare"),
            new CategoryAlias("healthcare", "healthcare", "Healthcare"),
            new CategoryAlias("medical", "healthcare", "Healthcare"),
            new CategoryAlias("health insurance", "healthcare", "Healthcare"),
            new CategoryAlias("edtech", "education_technology", "Education technology"),
            new CategoryAlias("education technology", "education_technology", "Education technology"),
            new CategoryAlias("e learning", "education_technology", "Education technology"),
            new CategoryAlias("ecommerce", "ecommerce", "E-commerce"),
            new CategoryAlias("e commerce", "ecommerce", "E-commerce"),
            new CategoryAlias("retail", "ecommerce", "E-commerce"),
            new CategoryAlias("climate tech", "climate_technology", "Climate technology"),
            new CategoryAlias("climate technology", "climate_technology", "Climate technology"),
            new CategoryAlias("climate", "climate_technology", "Climate technology"),
            new CategoryAlias("renewable energy", "climate_technology", "Climate technology"),
            new CategoryAlias("sustainability", "climate_technology", "Climate technology"),
            new CategoryAlias("space tech", "space_technology", "Space technology"),
            new CategoryAlias("aerospace", "space_technology", "Space technology"),
            new CategoryAlias("launch vehicles", "space_technology", "Space technology"),
            new CategoryAlias("earth observation", "space_technology", "Space technology"),
            new CategoryAlias("hyperspectral", "space_technology", "Space technology"),
            new CategoryAlias("satellite", "space_technology", "Space technology"),
            new CategoryAlias("observability", "observability", "Observability"),
            new CategoryAlias("site reliability engineering", "observability", "Observability"),
            new CategoryAlias("data collaboration", "data_platforms", "Data platforms"),
            new CategoryAlias("data platform", "data_platforms", "Data platforms"),
            new CategoryAlias("data infrastructure", "data_platforms", "Data platforms"),
            new CategoryAlias("geospatial analytics", "geospatial", "Geospatial technology"),
            new CategoryAlias("career tech", "professional_networks", "Professional networks"),
            new CategoryAlias("professional network", "professional_networks", "Professional networks"),
            new CategoryAlias("consumer internet", "consumer_internet", "Consumer internet"),
            new CategoryAlias("social impact", "social_impact", "Social impact"),
            new CategoryAlias("cybersecurity", "cybersecurity", "Cybersecurity"),
            new CategoryAlias("agritech", "agriculture_technology", "Agriculture technology"),
            new CategoryAlias("logistics", "logistics", "Logistics"),
            new CategoryAlias("mobility", "mobility", "Mobility"),
            new CategoryAlias("gaming", "gaming", "Gaming"),
            new CategoryAlias("robotics", "robotics", "Robotics"),
            new CategoryAlias("travel", "travel", "Travel"),
            new CategoryAlias("creator economy", "creator_economy", "Creator economy"),
            new CategoryAlias("microservices", "distributed_software", "Distributed software"),
            new CategoryAlias("distributed systems", "distributed_software", "Distributed software")
    );

    private static final List<CategoryAlias> DISCIPLINE_ALIASES = List.of(
            new CategoryAlias("computer science", "computer_science", "Computer science"),
            new CategoryAlias("software engineering", "software_engineering", "Software engineering"),
            new CategoryAlias("electrical engineering", "electrical_engineering", "Electrical engineering"),
            new CategoryAlias("mechanical engineering", "mechanical_engineering", "Mechanical engineering"),
            new CategoryAlias("aerospace engineering", "aerospace_engineering", "Aerospace engineering"),
            new CategoryAlias("data science", "data_science", "Data science"),
            new CategoryAlias("statistics", "statistics", "Statistics"),
            new CategoryAlias("physics", "physics", "Physics"),
            new CategoryAlias("mathematics", "mathematics", "Mathematics"),
            new CategoryAlias("economics", "economics", "Economics"),
            new CategoryAlias("finance", "finance", "Finance"),
            new CategoryAlias("business administration", "business", "Business"),
            new CategoryAlias("management", "business", "Business")
    );

    private static final List<String> IIT_CAMPUSES = List.of(
            "bombay", "delhi", "madras", "kanpur", "kharagpur", "hyderabad", "roorkee",
            "guwahati", "bhubaneswar", "patna", "gandhinagar", "indore", "mandi",
            "jodhpur", "ropar", "dhanbad", "tirupati", "palakkad", "dharwad", "jammu");

    public MatchAssessment score(ProfileResponse profile, DatabaseCandidate candidate) {
        List<FounderProfileFact> founderFacts = safeList(candidate.founderProfileFacts());
        List<CompanyEvidence> companyEvidence = safeList(candidate.companyEvidence());

        DimensionScore industry = scoreIndustry(profile, candidate, founderFacts, companyEvidence);
        DimensionScore skills = scoreSkills(profile, founderFacts);
        DimensionScore experience = scoreExperience(profile, founderFacts);
        DimensionScore education = scoreEducation(profile, founderFacts);
        DimensionScore location = scoreLocation(profile, candidate, companyEvidence);

        List<DimensionScore> dimensions = List.of(industry, skills, experience, education, location);
        int total = dimensions.stream().mapToInt(dimension -> dimension.score()).sum();
        List<String> commonalities = dimensions.stream()
                .flatMap(dimension -> dimension.supportingReasons().stream())
                .distinct().limit(4).toList();
        List<String> missingData = dimensions.stream()
                .flatMap(dimension -> dimension.missingData().stream())
                .distinct().toList();
        List<String> unavailableDimensions = new ArrayList<>();
        List<FounderProfileFact> founderInterestFacts = founderFactsOfType(founderFacts, INTEREST_FACT_TYPES);
        boolean hasCompanyInformation = isPresent(candidate.industry())
                || isPresent(candidate.companyDescription())
                || companyEvidence.stream()
                        .filter(CompanyEvidence::eligibleForMatching)
                        .anyMatch(item -> "company_product".equals(normalizeFactType(item.factType()))
                                && isPresent(item.value()));
        if (nonBlank(safeList(profile.interests())).isEmpty()
                || (!hasCompanyInformation && founderInterestFacts.isEmpty())) {
            unavailableDimensions.add("Industry and interest alignment");
        }
        if (nonBlank(safeList(profile.skills())).isEmpty()
                || founderFactsOfType(founderFacts, EXPERTISE_FACT_TYPES).isEmpty()) {
            unavailableDimensions.add("Skills and founder expertise");
        }
        if (!hasCandidateExperience(safeList(profile.experiences()), safeList(profile.projects()),
                profile.legacyExperience())
                || founderFactsOfType(founderFacts, EXPERIENCE_FACT_TYPES).isEmpty()) {
            unavailableDimensions.add("Relevant experience");
        }
        if (!hasCandidateEducation(profile)
                || founderFactsOfType(founderFacts, Set.of("education")).isEmpty()) {
            unavailableDimensions.add("Education");
        }
        if (nonBlank(safeList(profile.preferredLocations())).isEmpty() || !isPresent(candidate.location())) {
            unavailableDimensions.add("Location");
        }
        int availableDimensions = TOTAL_DIMENSIONS - unavailableDimensions.size();

        String category = total >= 70 ? "STRONG_ALIGNMENT"
                : total >= 40 ? "RELEVANT"
                : total > 0 ? "EXPLORE" : "NO_SUPPORTED_OVERLAP";
        String categoryLabel = total >= 70 ? "Strong alignment"
                : total >= 40 ? "Relevant"
                : total > 0 ? "Explore" : "No supported overlap yet";

        return new MatchAssessment(total, category, categoryLabel, dimensions,
                new EvidenceCoverage(availableDimensions, TOTAL_DIMENSIONS, unavailableDimensions),
                commonalities, missingData, candidateProfileGaps(profile));
    }

    private static DimensionScore scoreIndustry(ProfileResponse profile, DatabaseCandidate candidate,
                                                List<FounderProfileFact> founderFacts,
                                                List<CompanyEvidence> companyEvidence) {
        List<String> interests = nonBlank(safeList(profile.interests()));
        List<FounderProfileFact> founderInterests = founderFactsOfType(founderFacts, INTEREST_FACT_TYPES);
        List<String> companyTexts = new ArrayList<>();
        addIfPresent(companyTexts, candidate.industry());
        addIfPresent(companyTexts, candidate.companyDescription());
        companyEvidence.stream()
                .filter(CompanyEvidence::eligibleForMatching)
                .filter(evidence -> "company_product".equals(normalizeFactType(evidence.factType())))
                .map(item -> item.value()).filter(value -> isPresent(value))
                .forEach(companyTexts::add);

        Set<String> candidateCategories = categories(interests);
        Set<String> companyCategories = categories(companyTexts);
        for (FounderProfileFact fact : founderInterests) companyCategories.addAll(categories(fact.value()));

        Set<String> overlap = intersection(candidateCategories, companyCategories);
        int score = Math.min(INDUSTRY_MAX, overlap.size() * 15);
        List<String> reasons = overlap.stream()
                .map(category -> "Shared interest area: " + categoryLabel(category) + ".").toList();
        List<EvidenceLink> evidence = new ArrayList<>();
        for (String category : overlap) {
            founderInterests.stream().filter(fact -> categories(fact.value()).contains(category))
                    .map(fact -> founderEvidence(fact)).forEach(evidence::add);
            companyEvidence.stream()
                    .filter(CompanyEvidence::eligibleForMatching)
                    .filter(item -> "company_product".equals(normalizeFactType(item.factType()))
                            && categories(item.value()).contains(category))
                    .map(item -> companyEvidence(item)).forEach(evidence::add);
        }

        List<String> missing = new ArrayList<>();
        if (interests.isEmpty()) missing.add("Candidate profile interests are missing.");
        if (companyTexts.isEmpty()) missing.add("Supported company sector and product information is missing.");
        if (score == 0 && !interests.isEmpty() && !companyTexts.isEmpty()) {
            reasons = List.of("No normalized interest-category overlap is supported by the available company information.");
        }
        if (score > 0 && evidence.isEmpty()) {
            missing.add("The matched company sector has no source URL stored for this field.");
        }
        return dimension("industryInterest", "Industry and interest alignment",
                score, INDUSTRY_MAX, reasons, evidence, missing);
    }

    private static DimensionScore scoreSkills(ProfileResponse profile,
                                              List<FounderProfileFact> founderFacts) {
        List<String> skills = nonBlank(safeList(profile.skills()));
        List<FounderProfileFact> expertiseFacts = founderFactsOfType(founderFacts, EXPERTISE_FACT_TYPES);
        Map<String, FounderProfileFact> overlaps = new LinkedHashMap<>();
        Map<String, String> displayValues = new LinkedHashMap<>();
        for (String skill : skills) {
            String key = canonicalSkill(skill);
            if (key == null) continue;
            for (FounderProfileFact fact : expertiseFacts) {
                if (containsPhrase(fact.value(), key)) {
                    overlaps.putIfAbsent(key, fact);
                    displayValues.putIfAbsent(key, skill.trim());
                    break;
                }
            }
        }
        int score = Math.min(SKILLS_MAX, overlaps.size() * 10);
        List<String> reasons = overlaps.keySet().stream()
                .map(key -> "Shared expertise: " + displayValues.get(key) + ".").toList();
        List<EvidenceLink> evidence = overlaps.values().stream()
                .map(fact -> founderEvidence(fact)).toList();
        List<String> missing = new ArrayList<>();
        if (skills.isEmpty()) missing.add("Candidate profile skills are missing.");
        if (expertiseFacts.isEmpty()) missing.add("No founder-owned expertise or professional-focus evidence is available.");
        if (score == 0 && !skills.isEmpty() && !expertiseFacts.isEmpty()) {
            reasons = List.of("No exact, evidence-backed skill overlap was found in the founder's expertise or professional-focus facts.");
        }
        return dimension("skillsExpertise", "Skills and founder expertise",
                score, SKILLS_MAX, reasons, evidence, missing);
    }

    private static DimensionScore scoreExperience(ProfileResponse profile,
                                                  List<FounderProfileFact> founderFacts) {
        List<WorkExperienceRequest> experiences = safeList(profile.experiences());
        List<ProjectRequest> projects = safeList(profile.projects());
        List<FounderProfileFact> backgroundFacts = founderFactsOfType(founderFacts, EXPERIENCE_FACT_TYPES);
        boolean candidateHasExperience = hasCandidateExperience(experiences, projects, profile.legacyExperience());

        Map<String, FounderProfileFact> organizationMatches = new LinkedHashMap<>();
        for (WorkExperienceRequest experience : experiences) {
            if (experience == null || !isPresent(experience.companyName())) continue;
            String organization = canonicalOrganization(experience.companyName());
            if (organization == null) continue;
            for (FounderProfileFact fact : backgroundFacts) {
                if (organizationOccurs(organization, fact.value())) {
                    organizationMatches.putIfAbsent(organization, fact);
                    break;
                }
            }
        }

        List<String> candidateExperienceText = candidateExperienceText(experiences, projects,
                profile.legacyExperience());
        Set<String> candidateDomains = categories(candidateExperienceText);
        Set<String> founderDomains = new TreeSet<>();
        backgroundFacts.stream().map(fact -> fact.value())
                .forEach(value -> founderDomains.addAll(categories(value)));
        Set<String> domainMatches = intersection(candidateDomains, founderDomains);

        int score = (organizationMatches.isEmpty() ? 0 : 10) + (domainMatches.isEmpty() ? 0 : 10);
        List<String> reasons = new ArrayList<>();
        organizationMatches.keySet().stream().sorted()
                .forEach(name -> reasons.add("Shared organization experience: " + name + "."));
        domainMatches.stream().map(domain -> categoryLabel(domain))
                .forEach(domain -> reasons.add("Shared experience domain: " + domain + "."));
        List<EvidenceLink> evidence = new ArrayList<>();
        organizationMatches.values().stream().map(fact -> founderEvidence(fact))
                .forEach(evidence::add);
        for (String domain : domainMatches) {
            backgroundFacts.stream().filter(fact -> categories(fact.value()).contains(domain))
                    .map(fact -> founderEvidence(fact)).forEach(evidence::add);
        }

        List<String> missing = new ArrayList<>();
        if (!candidateHasExperience) missing.add("Candidate work experience and projects are missing.");
        if (backgroundFacts.isEmpty()) missing.add("No sourced founder work-history or professional-background facts are available.");
        if (score == 0 && candidateHasExperience && !backgroundFacts.isEmpty()) {
            reasons.clear();
            reasons.add("No exact organization or normalized experience-domain overlap is supported by both profiles.");
        }
        return dimension("relevantExperience", "Relevant experience", score,
                EXPERIENCE_MAX, reasons, evidence, missing);
    }

    private static DimensionScore scoreEducation(ProfileResponse profile,
                                                 List<FounderProfileFact> founderFacts) {
        List<EducationRequest> candidateEducation = new ArrayList<>(safeList(profile.educations()));
        boolean hasStructuredEducation = candidateEducation.stream().filter(education -> education != null)
                .anyMatch(education -> isPresent(join(education.institutionName(),
                        education.fieldOfStudy(), education.degree())));
        if (!hasStructuredEducation && isPresent(join(profile.institutionName(),
                profile.fieldOfStudy(), profile.degree()))) {
            candidateEducation.add(new EducationRequest(profile.institutionName(), profile.degree(),
                    profile.fieldOfStudy(), null,
                    profile.graduationYear() == null ? null : profile.graduationYear().toString(),
                    profile.educationGrade(), profile.educationLocation()));
        }
        if (candidateEducation.stream().filter(education -> education != null)
                .noneMatch(education -> isPresent(join(education.institutionName(),
                        education.fieldOfStudy(), education.degree())))
                && isPresent(profile.legacyEducation())) {
            candidateEducation.add(new EducationRequest(
                    profile.legacyEducation(), null, null, null, null, null, null));
        }
        List<FounderProfileFact> founderEducation = founderFactsOfType(founderFacts, Set.of("education"));
        Set<String> candidateInstitutions = new TreeSet<>();
        Set<String> candidateDisciplines = new TreeSet<>();
        boolean candidateHasEducation = false;
        for (EducationRequest education : candidateEducation) {
            if (education == null) continue;
            candidateInstitutions.addAll(institutionKeys(education.institutionName()));
            candidateDisciplines.addAll(disciplines(join(education.fieldOfStudy(), education.degree())));
            candidateHasEducation |= isPresent(join(education.institutionName(), education.fieldOfStudy(),
                    education.degree()));
        }
        Map<String, FounderProfileFact> institutionMatches = new LinkedHashMap<>();
        Map<String, FounderProfileFact> disciplineMatches = new LinkedHashMap<>();
        for (FounderProfileFact fact : founderEducation) {
            Set<String> founderInstitutions = institutionKeys(fact.value());
            Set<String> founderDisciplines = disciplines(fact.value());
            intersection(candidateInstitutions, founderInstitutions).forEach(key ->
                    institutionMatches.putIfAbsent(key, fact));
            for (EducationRequest education : candidateEducation) {
                if (education != null && isPresent(education.institutionName())
                        && containsPhrase(fact.value(), education.institutionName())) {
                    institutionMatches.putIfAbsent(canonicalInstitution(normalize(education.institutionName())), fact);
                }
            }
            intersection(candidateDisciplines, founderDisciplines).forEach(key ->
                    disciplineMatches.putIfAbsent(key, fact));
        }
        int score = (institutionMatches.isEmpty() ? 0 : 5) + (disciplineMatches.isEmpty() ? 0 : 5);
        List<String> reasons = new ArrayList<>();
        institutionMatches.keySet().stream()
                .forEach(institution -> reasons.add("Shared education institution: " + institution + "."));
        disciplineMatches.keySet().stream()
                .map(discipline -> disciplineLabel(discipline))
                .forEach(discipline -> reasons.add("Shared academic discipline: " + discipline + "."));
        List<EvidenceLink> evidence = new ArrayList<>();
        institutionMatches.values().stream().map(fact -> founderEvidence(fact))
                .forEach(evidence::add);
        disciplineMatches.values().stream().map(fact -> founderEvidence(fact))
                .forEach(evidence::add);
        List<String> missing = new ArrayList<>();
        if (!candidateHasEducation) missing.add("Candidate profile education is missing.");
        if (founderEducation.isEmpty()) missing.add("No founder-owned education evidence is available.");
        if (score == 0 && !candidateEducation.isEmpty() && !founderEducation.isEmpty()) {
            reasons.clear();
            reasons.add("No shared institution or supported academic-discipline overlap was found.");
        }
        return dimension("education", "Education", score, EDUCATION_MAX, reasons, evidence, missing);
    }

    private static DimensionScore scoreLocation(ProfileResponse profile, DatabaseCandidate candidate,
                                                List<CompanyEvidence> companyEvidence) {
        List<String> preferences = nonBlank(safeList(profile.preferredLocations()));
        String companyLocation = candidate.location();
        boolean locationKnown = isPresent(companyLocation);
        boolean matched = locationKnown && preferences.stream()
                .anyMatch(preference -> locationMatches(preference, companyLocation));
        List<String> reasons = matched
                ? List.of("Preferred location matches the listed company headquarters: " + companyLocation + ".")
                : List.of();
        List<EvidenceLink> evidence = matched ? companyEvidence.stream()
                .filter(item -> normalize(item.fieldName()).contains("location"))
                .map(item -> new EvidenceLink("company_location", companyLocation,
                        item.sourceType(), item.sourceUrl())).toList() : List.of();
        List<String> missing = new ArrayList<>();
        if (preferences.isEmpty()) missing.add("Candidate preferred locations are missing.");
        if (!locationKnown) missing.add("Company headquarters location is not available; no location points were awarded.");
        if (preferences.stream().anyMatch(preference -> isRemotePreference(preference))) {
            missing.add("Remote-work availability is not inferred from a company headquarters location.");
        }
        if (matched && evidence.isEmpty()) {
            missing.add("The company location has no source URL recorded.");
        }
        if (!matched && locationKnown && !preferences.isEmpty()) {
            reasons = List.of("No exact supported preferred-location match was found for the listed headquarters.");
        }
        return dimension("location", "Location", matched ? LOCATION_MAX : 0,
                LOCATION_MAX, reasons, evidence, missing);
    }

    private static List<String> candidateProfileGaps(ProfileResponse profile) {
        List<String> gaps = new ArrayList<>();
        if (nonBlank(safeList(profile.interests())).isEmpty()) gaps.add("Interests");
        if (nonBlank(safeList(profile.skills())).isEmpty()) gaps.add("Skills");
        if (!hasCandidateExperience(safeList(profile.experiences()), safeList(profile.projects()),
                profile.legacyExperience())) gaps.add("Work experience or projects");
        if (!hasCandidateEducation(profile)) gaps.add("Education");
        if (nonBlank(safeList(profile.preferredLocations())).isEmpty()) gaps.add("Preferred locations");
        return List.copyOf(gaps);
    }

    private static boolean hasCandidateEducation(ProfileResponse profile) {
        return safeList(profile.educations()).stream().filter(education -> education != null)
                .anyMatch(education -> isPresent(join(education.institutionName(),
                        education.fieldOfStudy(), education.degree())))
                || isPresent(join(profile.institutionName(), profile.fieldOfStudy(), profile.degree()))
                || isPresent(profile.legacyEducation());
    }

    private static boolean hasCandidateExperience(List<WorkExperienceRequest> experiences,
                                                  List<ProjectRequest> projects,
                                                  String legacyExperience) {
        return experiences.stream().filter(experience -> experience != null)
                .anyMatch(experience -> isPresent(join(experience.companyName(), experience.roleTitle(),
                        experience.description(), experience.technologies())))
                || projects.stream().filter(project -> project != null)
                .anyMatch(project -> isPresent(join(project.title(), project.description(), project.technologies())))
                || isPresent(legacyExperience);
    }

    private static List<String> candidateExperienceText(List<WorkExperienceRequest> experiences,
                                                        List<ProjectRequest> projects,
                                                        String legacyExperience) {
        List<String> values = new ArrayList<>();
        for (WorkExperienceRequest experience : experiences) {
            if (experience != null) values.add(join(experience.companyName(), experience.roleTitle(),
                    experience.description(), experience.technologies()));
        }
        for (ProjectRequest project : projects) {
            if (project != null) values.add(join(project.title(), project.description(), project.technologies()));
        }
        addIfPresent(values, legacyExperience);
        return values.stream().filter(value -> isPresent(value)).toList();
    }

    private static List<FounderProfileFact> founderFactsOfType(List<FounderProfileFact> facts,
                                                               Set<String> allowedTypes) {
        return facts.stream().filter(fact -> fact != null && isPresent(fact.value()))
                .filter(FounderProfileFact::eligibleForMatching)
                .filter(fact -> allowedTypes.contains(normalizeFactType(fact.factType()))).toList();
    }

    private static Set<String> categories(List<String> values) {
        Set<String> result = new TreeSet<>();
        for (String value : values) result.addAll(categories(value));
        return result;
    }

    private static Set<String> categories(String text) {
        Set<String> result = new TreeSet<>();
        if (!isPresent(text)) return result;
        String normalized = normalize(text);
        for (CategoryAlias alias : CATEGORY_ALIASES) {
            if (containsPhrase(normalized, alias.phrase())) result.add(alias.key());
        }
        return result;
    }

    private static Set<String> disciplines(String text) {
        Set<String> result = new TreeSet<>();
        if (!isPresent(text)) return result;
        String normalized = normalize(text);
        for (CategoryAlias alias : DISCIPLINE_ALIASES) {
            if (containsPhrase(normalized, alias.phrase())) result.add(alias.key());
        }
        return result;
    }

    private static Set<String> institutionKeys(String text) {
        Set<String> result = new TreeSet<>();
        if (!isPresent(text)) return result;
        String normalized = normalize(text);
        String canonical = canonicalInstitution(normalized);
        for (String campus : IIT_CAMPUSES) {
            String campusName = canonicalCampus(campus);
            if (containsPhrase(normalized, "iit " + campus)
                    || containsPhrase(normalized, "indian institute of technology " + campus)
                    || campus.equals("bombay") && containsPhrase(normalized, "iit mumbai")
                    || campus.equals("madras") && containsPhrase(normalized, "iit chennai")) {
                result.add("iit " + campusName);
            }
        }
        if (containsPhrase(normalized, "uc berkeley")
                || containsPhrase(normalized, "university of california berkeley")) {
            result.add("uc berkeley");
        }
        if (containsPhrase(normalized, "columbia engineering")
                || containsPhrase(normalized, "columbia university")) {
            result.add("columbia university");
        }
        if (result.isEmpty()) result.add(canonical);
        return result;
    }

    private static String canonicalInstitution(String normalized) {
        String value = normalized.replace("indian institute of technology", "iit");
        if (value.startsWith("iit mumbai")) return value.replaceFirst("^iit mumbai", "iit bombay");
        if (value.startsWith("iit chennai")) return value.replaceFirst("^iit chennai", "iit madras");
        return value;
    }

    private static String canonicalCampus(String campus) {
        return switch (campus) {
            case "bombay" -> "bombay";
            case "madras" -> "madras";
            case "ropar" -> "ropar";
            case "dhanbad" -> "dhanbad";
            default -> campus;
        };
    }

    private static String canonicalSkill(String skill) {
        String normalized = normalize(skill);
        if (normalized.length() < 3 || SKILL_GENERIC_TERMS.contains(normalized)) return null;
        return switch (normalized) {
            case "react js", "react javascript" -> "react";
            case "node js", "node javascript" -> "node js";
            case "postgres" -> "postgresql";
            default -> normalized;
        };
    }

    private static boolean containsPhrase(String text, String phrase) {
        if (!isPresent(text) || !isPresent(phrase)) return false;
        String normalizedText = " " + normalize(text) + " ";
        String normalizedPhrase = " " + normalize(phrase) + " ";
        return normalizedText.contains(normalizedPhrase);
    }

    private static String canonicalOrganization(String organization) {
        String normalized = normalize(organization)
                .replaceAll("\\b(incorporated|corporation|corp|limited|ltd|llc|plc|inc)\\b", " ")
                .replaceAll("\\s+", " ").trim();
        normalized = switch (normalized) {
            case "facebook", "meta platforms", "meta platforms inc" -> "meta";
            case "google llc", "google inc" -> "google";
            default -> normalized;
        };
        return normalized.length() < 3 ? null : normalized;
    }

    private static boolean organizationOccurs(String canonicalOrganization, String factValue) {
        if (!isPresent(factValue)) return false;
        if ("meta".equals(canonicalOrganization)) {
            return containsPhrase(factValue, "meta") || containsPhrase(factValue, "facebook");
        }
        return containsPhrase(factValue, canonicalOrganization);
    }

    private static boolean locationMatches(String preference, String companyLocation) {
        String normalizedPreference = normalizeLocation(preference);
        if (normalizedPreference.isBlank() || isRemotePreference(preference)) return false;
        List<String> actualParts = java.util.Arrays.stream(companyLocation.split("[,;|]"))
                .map(value -> normalizeLocation(value))
                .filter(value -> isPresent(value)).toList();
        if ("anywhere in india".equals(normalizedPreference) || "india".equals(normalizedPreference)) {
            return actualParts.contains("india");
        }
        return actualParts.contains(normalizedPreference);
    }

    private static String normalizeLocation(String value) {
        String normalized = normalize(value);
        return switch (normalized) {
            case "bangalore" -> "bengaluru";
            case "bombay" -> "mumbai";
            case "new delhi", "delhi ncr" -> "delhi";
            case "gurgaon" -> "gurugram";
            case "madras" -> "chennai";
            case "calcutta" -> "kolkata";
            case "remote anywhere", "work from home" -> "remote";
            default -> normalized;
        };
    }

    private static boolean isRemotePreference(String value) {
        String normalized = normalizeLocation(value);
        return "remote".equals(normalized) || "remote anywhere".equals(normalized)
                || "work from home".equals(normalized);
    }

    private static String normalizeFactType(String factType) {
        return normalize(factType).replace(' ', '_');
    }

    private static String normalize(String value) {
        if (value == null || value.isBlank()) return "";
        return Normalizer.normalize(value, Normalizer.Form.NFKD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ")
                .replaceAll("\\s+", " ").trim();
    }

    private static Set<String> intersection(Set<String> left, Set<String> right) {
        Set<String> overlap = new TreeSet<>(left);
        overlap.retainAll(right);
        return overlap;
    }

    private static DimensionScore dimension(String key, String label, int score, int maximum,
                                            List<String> reasons, List<EvidenceLink> evidence,
                                            List<String> missingData) {
        return new DimensionScore(key, label, score, maximum, List.copyOf(reasons),
                dedupeEvidence(evidence), List.copyOf(missingData));
    }

    private static List<EvidenceLink> dedupeEvidence(List<EvidenceLink> evidence) {
        Map<String, EvidenceLink> unique = new LinkedHashMap<>();
        for (EvidenceLink item : evidence) {
            if (item != null) unique.putIfAbsent(item.sourceUrl() + "|" + item.value(), item);
        }
        return List.copyOf(unique.values());
    }

    private static EvidenceLink founderEvidence(FounderProfileFact fact) {
        return new EvidenceLink(fact.factType(), fact.value(), fact.sourceType(), fact.sourceUrl());
    }

    private static EvidenceLink companyEvidence(CompanyEvidence evidence) {
        return new EvidenceLink(evidence.factType(), evidence.value(), evidence.sourceType(), evidence.sourceUrl());
    }

    private static String categoryLabel(String key) {
        return CATEGORY_ALIASES.stream().filter(alias -> alias.key().equals(key))
                .map(alias -> alias.label()).findFirst().orElse(key.replace('_', ' '));
    }

    private static String disciplineLabel(String key) {
        return DISCIPLINE_ALIASES.stream().filter(alias -> alias.key().equals(key))
                .map(alias -> alias.label()).findFirst().orElse(key.replace('_', ' '));
    }

    private static List<String> nonBlank(List<String> values) {
        return values.stream().filter(value -> isPresent(value))
                .map(value -> value.trim()).toList();
    }

    private static <T> List<T> safeList(List<T> values) {
        return values == null ? List.of() : values;
    }

    private static void addIfPresent(List<String> values, String value) {
        if (isPresent(value)) values.add(value);
    }

    private static String join(String... values) {
        return java.util.Arrays.stream(values).filter(value -> isPresent(value))
                .map(value -> value.trim()).reduce((left, right) -> left + " " + right).orElse("");
    }

    private static boolean isPresent(String value) {
        return value != null && !value.isBlank();
    }

    private record CategoryAlias(String phrase, String key, String label) {}
}
