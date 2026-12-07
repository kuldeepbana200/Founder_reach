package com.proofr.founderreach.resume;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.proofr.founderreach.auth.CurrentUserService;
import com.proofr.founderreach.profile.ProfileService;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.tika.exception.TikaException;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.parser.AutoDetectParser;
import org.apache.tika.parser.ParseContext;
import org.apache.tika.sax.BodyContentHandler;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.xml.sax.SAXException;

@Service
public class ResumeService {
    private static final long MAX_SIZE = 10 * 1024 * 1024;
    private static final Pattern INDEXED_PATH = Pattern.compile(
            "^(education|experience|skills|projects|certifications|achievements|publications|research|leadership|extracurricular|interests)\\[(\\d{1,3})\\](?:\\.(.+))?$");
    private static final Pattern PERSONAL_PATH = Pattern.compile(
            "^personal\\.(fullName|email|phone|linkedInUrl|githubUrl|portfolioUrl)$");
    private static final Pattern EMAIL_PATTERN = Pattern.compile(
            "(?i)[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}");
    private static final Pattern PHONE_PATTERN = Pattern.compile(
            "(?<!\\w)(?:\\+\\d{1,3}[\\s().-]?)?(?:\\d[\\s().-]?){8,14}\\d(?!\\w)");
    private static final Pattern URL_PATTERN = Pattern.compile(
            "(?i)(?<![@\\w])(?:https?://[^\\s<>]+|(?:www\\.)?(?:linkedin\\.com/[^\\s<>]+|github\\.com/[^\\s<>]+)|www\\.[a-z0-9][a-z0-9.-]*\\.[a-z]{2,}(?:/[^\\s<>]*)?)");
    private static final Pattern LINKEDIN_PROFILE_PATTERN = Pattern.compile(
            "(?i)^(?:https?://)?(?:www\\.)?linkedin\\.com/in/[a-z0-9._%-]+/?(?:[?#][^\\s<>]*)?$");
    private static final Pattern GITHUB_PROFILE_PATTERN = Pattern.compile(
            "(?i)^(?:https?://)?(?:www\\.)?github\\.com/[a-z0-9](?:[a-z0-9-]{0,37}[a-z0-9])?/?(?:[?#][^\\s<>]*)?$");
    private static final Pattern STANDALONE_LINK_LINE_PATTERN = Pattern.compile(
            "(?i)^(?:mailto:[^\\s<>]+|https?://[^\\s<>]+|(?:www\\.)?(?:linkedin\\.com|github\\.com)/[^\\s<>]+)$");
    private static final Pattern NAME_PATTERN = Pattern.compile(
            "(?iu)[\\p{L}][\\p{L}'’.-]*(?:\\s+[\\p{L}][\\p{L}'’.-]*){1,3}");
    private static final Pattern CANDIDATE_ID_PATTERN = Pattern.compile(
            "(?iu)\\b(?:candidate|student|application|roll|registration|employee|applicant)\\s*(?:id|no\\.?|number|#)\\b");
    private static final Pattern EXPERIENCE_ACTION_LINE_PATTERN = Pattern.compile(
            "(?iu)^(?:analy[sz]ed|architected|automated|boosted|built|collaborated|conducted|configured|coordinated|created|cut|decreased|delivered|deployed|designed|developed|drove|engineered|enhanced|established|executed|helped|improved|implemented|increased|integrated|launched|led|managed|mentored|migrated|optimi[sz]ed|orchestrated|owned|performed|provided|reduced|refactored|represented|researched|restructured|scaled|spearheaded|streamlined|supported|tested|trained|used|worked)\\b");
    private static final String YEAR_PATTERN = "(?:19|20|21)\\d{2}";
    private static final String MONTH_NAME_PATTERN = "(?:Jan(?:uary)?|Feb(?:ruary)?|Mar(?:ch)?|Apr(?:il)?|May|Jun(?:e)?|Jul(?:y)?|Aug(?:ust)?|Sep(?:t(?:ember)?)?|Oct(?:ober)?|Nov(?:ember)?|Dec(?:ember)?)";
    private static final String DATE_TOKEN_PATTERN = "(?:" + MONTH_NAME_PATTERN + "\\.?\\s+" + YEAR_PATTERN
            + "|" + YEAR_PATTERN + "\\s*[/.-]\\s*(?:0?[1-9]|1[0-2])"
            + "|(?:0?[1-9]|1[0-2])\\s*[/.-]\\s*" + YEAR_PATTERN
            + "|" + YEAR_PATTERN + ")";
    private static final Pattern DATE_RANGE_PATTERN = Pattern.compile("(?i)(?<start>" + DATE_TOKEN_PATTERN
            + ")\\s*(?:[-–—]|\\bto\\b)\\s*(?<end>(?:present|current|now|" + DATE_TOKEN_PATTERN + "))");
    private static final Pattern ROLE_AT_COMPANY = Pattern.compile(
            "(?iu)^(.{2,100}?)\\s+at\\s+(.{2,120})$");
    private static final Pattern COMPANY_ROLE = Pattern.compile(
            "(?iu)^(.{2,120}?)\\s+[|–—-]\\s+(.{2,100})$");
    private static final Pattern DEGREE_PATTERN = Pattern.compile(
            "(?i)\\b(Bachelor(?:'s)?\\s+of\\s+(?:Technology|Engineering|Science|Commerce|Arts|Architecture|Law|Computer Applications|Business Administration)"
                    + "|Master(?:'s)?\\s+of\\s+(?:Technology|Engineering|Science|Commerce|Arts|Architecture|Law|Computer Applications|Business Administration)"
                    + "|B\\.?\\s?Tech\\.?|B\\.?\\s?E\\.?|B\\.?\\s?Sc\\.?|B\\.?\\s?Com\\.?|B\\.?\\s?A\\.?|B\\.?\\s?Arch\\.?|BCA|BBA|MBBS|LLB"
                    + "|M\\.?\\s?Tech\\.?|M\\.?\\s?E\\.?|M\\.?\\s?Sc\\.?|M\\.?\\s?Com\\.?|M\\.?\\s?A\\.?|M\\.?\\s?Arch\\.?|MBA|MCA|LLM"
                    + "|Ph\\.?D\\.?|Diploma|Bachelor(?:'s)?|Master(?:'s)?)\\b");
    private static final Map<String, List<String>> INDEXED_FIELDS = Map.ofEntries(
            Map.entry("education",
                    List.of("institutionName", "degree", "fieldOfStudy", "startYear", "graduationYear", "grade",
                            "location", "suggestion")),
            Map.entry("experience",
                    List.of("companyName", "roleTitle", "employmentType", "startDate", "endDate", "responsibilities",
                            "achievements", "technologies", "suggestion")),
            Map.entry("skills", List.of("", "suggestion")),
            Map.entry("projects", List.of("title", "description", "technologies", "contributions", "achievements")),
            Map.entry("certifications", List.of("")),
            Map.entry("achievements", List.of("")),
            Map.entry("publications", List.of("")),
            Map.entry("research", List.of("")),
            Map.entry("leadership", List.of("")),
            Map.entry("extracurricular", List.of("")),
            Map.entry("interests", List.of("")));

    private final JdbcTemplate jdbc;
    private final CurrentUserService currentUserService;
    private final ObjectMapper objectMapper;
    private final Environment environment;
    private final ProfileService profileService;
    private final List<String> skillDictionary;

    public ResumeService(JdbcTemplate jdbc, CurrentUserService currentUserService,
            ObjectMapper objectMapper, Environment environment,
            ProfileService profileService,
            @Value("${app.resume.skills}") String configuredSkills) {
        this.jdbc = jdbc;
        this.currentUserService = currentUserService;
        this.objectMapper = objectMapper;
        this.environment = environment;
        this.profileService = profileService;
        this.skillDictionary = Arrays.stream(configuredSkills.split(","))
                .map(String::trim)
                .filter(skill -> !skill.isBlank())
                .sorted(Comparator.comparingInt(String::length).reversed())
                .toList();
    }

    @Transactional
    public ResumeTypes.ResumeResponse upload(MultipartFile file) {
        if (file.isEmpty())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Resume file is empty.");
        if (file.getSize() > MAX_SIZE)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Resume exceeds the 10 MB limit.");
        String originalFilename = file.getOriginalFilename();
        String filename = originalFilename == null ? "resume" : originalFilename;
        String lower = filename.toLowerCase(Locale.ROOT);
        if (!lower.endsWith(".pdf") && !lower.endsWith(".docx")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only PDF and DOCX resumes are supported.");
        }

        UUID userId = currentUserService.requireUser().getId();
        String mime;
        try (InputStream input = file.getInputStream()) {
            mime = new org.apache.tika.Tika().detect(input);
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Resume MIME type could not be validated.", ex);
        }
        if (!mime.contains("pdf") && !mime.contains("wordprocessingml")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The uploaded file is not a valid PDF or DOCX.");
        }

        String storedName = userId + "_" + UUID.randomUUID() + (lower.endsWith(".pdf") ? ".pdf" : ".docx");
        Path storage = storageDirectory();
        try (InputStream input = file.getInputStream()) {
            Files.copy(input, storage.resolve(storedName), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "The resume could not be stored.", ex);
        }

        UUID id = jdbc.queryForObject("""
                INSERT INTO user_resume(user_id, original_filename, stored_filename, mime_type, file_size, parse_status)
                VALUES (?, ?, ?, ?, ?, 'UPLOADED') RETURNING id
                """, UUID.class, userId, filename, storedName, mime, file.getSize());
        return current(id);
    }

    public ResumeTypes.ResumeResponse parse(UUID resumeId) {
        UUID userId = currentUserService.requireUser().getId();
        ResumeRow row = resumeRow(resumeId, userId);
        Path file = storageDirectory().resolve(row.storedFilename());
        if (!Files.isRegularFile(file)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "The stored resume file is unavailable.");
        }
        BodyContentHandler handler = new BodyContentHandler(-1);
        String extractedText;
        try (InputStream input = Files.newInputStream(file)) {
            new AutoDetectParser().parse(input, handler, new Metadata(), new ParseContext());
            extractedText = handler.toString();
        } catch (IOException | SAXException | TikaException ex) {
            jdbc.update("""
                    UPDATE user_resume SET extracted_text=?, extracted_json='{}'::jsonb, parse_status='FAILED',
                        review_status='REVIEW_REQUIRED', approved_json=NULL, approved_at=NULL,
                        parse_message=?, updated_at=now() WHERE id=? AND user_id=?
                    """,
                    handler.toString(),
                    "The document text could not be extracted. Confirm that the PDF or DOCX is readable. Scanned/image-only PDFs require OCR, which is not configured.",
                    resumeId, userId);
            return current(resumeId);
        }
        String text = normalizeResumeText(extractedText);
        if (text.isBlank()) {
            jdbc.update("""
                    UPDATE user_resume SET extracted_text=?, extracted_json='{}'::jsonb,
                        parse_status='OCR_REQUIRED', review_status='REVIEW_REQUIRED',
                        approved_json=NULL, approved_at=NULL, parse_message=?, updated_at=now()
                    WHERE id=? AND user_id=?
                    """, extractedText,
                    "No readable text was extracted. Confirm that the document contains text; scanned/image-only PDFs require OCR, which is not configured.",
                    resumeId, userId);
            return current(resumeId);
        }

        jdbc.update("""
                UPDATE user_resume SET extracted_text=?, parse_status='EXTRACTING',
                review_status='NOT_REVIEWED', approved_json=NULL, approved_at=NULL,
                parse_message=NULL, updated_at=now() WHERE id=? AND user_id=?
                """, extractedText, resumeId, userId);
        try {
            List<ResumeTypes.ReviewField> facts = extractFacts(text);
            ResumeTypes.Extraction extraction = toExtraction(facts);
            String json = objectMapper.writeValueAsString(extraction);
            jdbc.update("""
                    UPDATE user_resume SET extracted_json=?::jsonb, parse_status='EXTRACTED',
                        review_status='REVIEW_REQUIRED', parse_message=NULL, updated_at=now()
                    WHERE id=? AND user_id=?
                    """, json, resumeId, userId);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Could not encode the structured resume extraction.", ex);
        }
        return current(resumeId);
    }

    @Transactional
    public ResumeTypes.ResumeResponse approve(UUID resumeId, ResumeApprovalRequest request) {
        UUID userId = currentUserService.requireUser().getId();
        ResumeRow row = resumeRow(resumeId, userId);
        if (!"EXTRACTED".equals(row.parseStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Extract a readable resume before approving its profile.");
        }
        ResumeTypes.Extraction extraction = readExtraction(row.extractedJson());
        if (extraction == null || extraction.reviewFields() == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Resume extraction is unavailable for review.");
        }
        LinkedHashSet<String> selectedPaths = new LinkedHashSet<>(
                request.approvedFieldPaths() == null ? List.of() : request.approvedFieldPaths());
        Map<String, ResumeTypes.ReviewField> originalFacts = new LinkedHashMap<>();
        for (ResumeTypes.ReviewField fact : extraction.reviewFields())
            originalFacts.putIfAbsent(fact.path(), fact);
        List<ResumeTypes.ReviewField> reviewedFields = normalizeReviewedFields(
                extraction.reviewFields(), request.reviewFields());
        Map<String, ResumeTypes.ReviewField> factsByPath = new LinkedHashMap<>();
        for (ResumeTypes.ReviewField fact : reviewedFields)
            factsByPath.putIfAbsent(fact.path(), fact);
        List<ResumeTypes.ReviewField> approvedFacts = new ArrayList<>();
        for (String path : selectedPaths) {
            ResumeTypes.ReviewField fact = factsByPath.get(path);
            if (fact == null || "NOT_FOUND".equals(fact.extractionStatus())
                    || !originalFacts.containsKey(path) && !"USER_PROVIDED".equals(fact.extractionStatus())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Only reviewed resume fields can be approved.");
            }
            approvedFacts.add(fact);
        }
        profileService.saveProfile(request.profile());
        try {
            String approvedJson = objectMapper.writeValueAsString(
                    new ApprovedResume(request.profile(), approvedFacts));
            jdbc.update("""
                    UPDATE user_resume SET approved_json=?::jsonb, review_status='APPROVED',
                        approved_at=now(), updated_at=now() WHERE id=? AND user_id=?
                    """, approvedJson, resumeId, userId);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Could not encode the approved resume profile.", ex);
        }
        return current(resumeId);
    }

    private static List<ResumeTypes.ReviewField> normalizeReviewedFields(
            List<ResumeTypes.ReviewField> originalFields,
            List<ResumeTypes.ReviewField> submittedFields) {
        if (submittedFields == null)
            return originalFields;
        Map<String, ResumeTypes.ReviewField> originals = new LinkedHashMap<>();
        for (ResumeTypes.ReviewField field : originalFields)
            originals.putIfAbsent(field.path(), field);

        LinkedHashMap<String, ResumeTypes.ReviewField> reviewed = new LinkedHashMap<>();
        for (ResumeTypes.ReviewField submitted : submittedFields) {
            if (submitted == null || !validPath(submitted.path()) || submitted.value() == null
                    || submitted.value().length() > 3_000) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A reviewed resume fact is invalid.");
            }
            if (reviewed.containsKey(submitted.path())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A reviewed resume fact path is duplicated.");
            }
            ResumeTypes.ReviewField original = originals.get(submitted.path());
            if (original != null) {
                if (!java.util.Objects.equals(original.evidence(), submitted.evidence())
                        || !java.util.Objects.equals(original.section(), submitted.section())) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                            "Resume evidence and section labels cannot be changed during review.");
                }
                boolean edited = !java.util.Objects.equals(original.value(), submitted.value().trim());
                reviewed.put(submitted.path(), edited
                        ? new ResumeTypes.ReviewField(original.path(), submitted.value().trim(),
                                original.evidence(), original.section() + " · edited by user",
                                "LOW", "REQUIRES_REVIEW", true)
                        : original);
                continue;
            }

            if (!isUserAddablePath(submitted.path())
                    || !"User-provided during resume review.".equals(submitted.evidence())
                    || !"Manual entry".equals(submitted.section())
                    || submitted.value().isBlank()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Only user-added resume facts can be added during resume review.");
            }
            reviewed.put(submitted.path(), new ResumeTypes.ReviewField(
                    submitted.path(), submitted.value().trim(), submitted.evidence(), submitted.section(),
                    "LOW", "USER_PROVIDED", true));
        }
        return List.copyOf(reviewed.values());
    }

    private static boolean isUserAddablePath(String path) {
        return validPath(path);
    }

    @Transactional(readOnly = true)
    public ResumeTypes.ResumeResponse current(UUID resumeId) {
        UUID userId = currentUserService.requireUser().getId();
        return jdbc.query("""
                SELECT id, original_filename, mime_type, file_size, parse_status, parse_message,
                       review_status, approved_at, extracted_json, created_at
                FROM user_resume WHERE id=? AND user_id=?
                """, (rs, row) -> mapResume(rs), resumeId, userId)
                .stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Resume was not found."));
    }

    @Transactional(readOnly = true)
    public ResumeTypes.ResumeResponse latest() {
        UUID userId = currentUserService.requireUser().getId();
        return jdbc.query("""
                SELECT id, original_filename, mime_type, file_size, parse_status, parse_message,
                       review_status, approved_at, extracted_json, created_at
                FROM user_resume WHERE user_id=? ORDER BY created_at DESC LIMIT 1
                """, (rs, row) -> mapResume(rs), userId)
                .stream().findFirst().orElse(null);
    }

    @Transactional(readOnly = true)
    public ResumeTypes.AttachmentAvailability latestAttachmentAvailability() {
        UUID userId = currentUserService.requireUser().getId();
        List<String> storedFilenames = jdbc.query("""
                SELECT stored_filename
                FROM user_resume
                WHERE user_id=?
                ORDER BY created_at DESC
                LIMIT 1
                """, (rs, row) -> rs.getString("stored_filename"), userId);
        if (storedFilenames.isEmpty()) {
            return new ResumeTypes.AttachmentAvailability(false,
                    "No uploaded resume file is available for this account.");
        }
        Path file = storageDirectory().resolve(storedFilenames.get(0));
        if (!Files.isRegularFile(file) || !Files.isReadable(file)) {
            return new ResumeTypes.AttachmentAvailability(false,
                    "A saved resume record exists, but its original file is unavailable and cannot be attached.");
        }
        return new ResumeTypes.AttachmentAvailability(true, null);
    }

    @Transactional
    public void remove(UUID resumeId) {
        UUID userId = currentUserService.requireUser().getId();
        List<String> stored = jdbc.query("""
                SELECT stored_filename FROM user_resume WHERE id=? AND user_id=?
                """, (rs, row) -> rs.getString(1), resumeId, userId);
        if (stored.isEmpty())
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resume was not found.");
        try {
            Files.deleteIfExists(storageDirectory().resolve(stored.get(0)));
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "The resume file could not be removed.",
                    ex);
        }
        jdbc.update("DELETE FROM user_resume WHERE id=? AND user_id=?", resumeId, userId);
    }

    List<ResumeTypes.ReviewField> extractFacts(String fullText) {
        LinkedHashMap<String, ResumeTypes.ReviewField> facts = new LinkedHashMap<>();
        String[] lines = fullText.split("\\n", -1);
        String section = "other";
        int educationIndex = -1;
        int experienceIndex = -1;
        int educationSuggestionIndex = 0;
        int projectIndex = -1;
        int certificationIndex = 0;
        int skillIndex = 0;
        int achievementIndex = 0;
        int leadershipIndex = 0;
        int extracurricularIndex = 0;
        int interestIndex = 0;
        boolean projectBlockHasTitle = false;
        boolean contactHeader = true;
        Set<String> seenSkills = new LinkedHashSet<>();
        Set<String> seenSkillSuggestions = new LinkedHashSet<>();

        for (String rawLine : lines) {
            String trimmedRaw = rawLine.trim();
            String line = trimmedRaw;
            if (line.isBlank()) {
                if ("projects".equals(section))
                    projectBlockHasTitle = false;
                continue;
            }

            InlineSection inlineSection = inlineSection(line, section);
            if (inlineSection != null) {
                if (isMajorSection(inlineSection.section()) || isContactBoundaryHeading(line))
                    contactHeader = false;
                if ("experience".equals(inlineSection.section())) {
                    experienceIndex = nextExperienceIndex(facts);
                } else if ("experience".equals(section)) {
                    experienceIndex = -1;
                }
                section = inlineSection.section();
                line = inlineSection.content();
            } else {
                String detectedSection = sectionForHeading(line);
                if (detectedSection != null) {
                    if (isMajorSection(detectedSection) || isContactBoundaryHeading(line))
                        contactHeader = false;
                    if ("experience".equals(detectedSection)) {
                        experienceIndex = nextExperienceIndex(facts);
                    } else if ("experience".equals(section)) {
                        experienceIndex = -1;
                    }
                    section = detectedSection;
                    if ("projects".equals(section))
                        projectBlockHasTitle = false;
                    continue;
                }
            }

            if (line.isBlank())
                continue;
            if (contactHeader) {
                addContactFacts(facts, trimmedRaw);
            } else if (isStandaloneLinkLine(line)) {
                continue;
            }

            String labelledName = labelledValue(line, "full name|name");
            if (labelledName != null) {
                addFact(facts, "personal.fullName", labelledName, trimmedRaw,
                        "Contact details", "HIGH", false);
            }

            if ("education".equals(section)) {
                DateRange educationDates = dateRange(line);
                String educationLine = withoutDateRange(line);
                String institution = labelledValue(educationLine, "institution(?: name)?|university|college|school");
                if (institution == null && isInstitutionLine(educationLine))
                    institution = stripBullet(educationLine);
                if (institution != null) {
                    educationIndex = nextIndexedField(facts, "education", educationIndex, "institutionName");
                    addFact(facts, "education[" + educationIndex + "].institutionName",
                            cleanInstitution(withoutDateRange(institution)), trimmedRaw, "Education", "MEDIUM", true);
                }
                if (educationIndex < 0)
                    educationIndex = 0;
                boolean recognized = institution != null;

                String degree = labelledValue(educationLine, "degree|qualification");
                if (degree == null) {
                    Matcher degreeMatch = DEGREE_PATTERN.matcher(educationLine);
                    if (degreeMatch.find())
                        degree = degreeMatch.group();
                }
                if (degree != null) {
                    addFact(facts, "education[" + educationIndex + "].degree",
                            degree.trim(), trimmedRaw, "Education", "MEDIUM", true);
                    recognized = true;
                }

                String fieldOfStudy = labelledValue(educationLine, "field of study|specialization|major");
                if (fieldOfStudy == null)
                    fieldOfStudy = fieldOfStudyFromDegree(educationLine);
                if (fieldOfStudy != null) {
                    addFact(facts, "education[" + educationIndex + "].fieldOfStudy",
                            fieldOfStudy, trimmedRaw, "Education", "MEDIUM", true);
                    recognized = true;
                }

                String grade = labelledValue(educationLine, "grade|cgpa|gpa|percentage|percent");
                if (grade == null)
                    grade = gradeFromEducation(educationLine);
                if (grade != null) {
                    addFact(facts, "education[" + educationIndex + "].grade",
                            grade, trimmedRaw, "Education", "MEDIUM", true);
                    recognized = true;
                }

                String location = labelledValue(educationLine, "location|city");
                if (location != null) {
                    addFact(facts, "education[" + educationIndex + "].location",
                            location, trimmedRaw, "Education", "MEDIUM", true);
                    recognized = true;
                }

                String graduationYear = labelledValue(educationLine,
                        "graduation year|year of graduation|expected graduation|passing year");
                if (graduationYear == null) {
                    Matcher year = Pattern.compile(
                            "(?i)(?:class of|graduat(?:ed|ion)?|expected|pass(?:ed)? out)[^\\d]{0,24}((?:19|20|21)\\d{2})")
                            .matcher(educationLine);
                    if (year.find())
                        graduationYear = year.group(1);
                }
                if (graduationYear == null && educationDates == null) {
                    Matcher year = Pattern.compile("\\b(?:19|20|21)\\d{2}\\b").matcher(line);
                    if (year.find())
                        graduationYear = year.group();
                }
                if (graduationYear != null) {
                    Matcher year = Pattern.compile("\\b(?:19|20|21)\\d{2}\\b").matcher(graduationYear);
                    if (year.find()) {
                        addFact(facts, "education[" + educationIndex + "].graduationYear",
                                year.group(), trimmedRaw, "Education", "MEDIUM", true);
                        recognized = true;
                    }
                }

                if (educationDates != null) {
                    String startYear = yearFromDateToken(educationDates.start());
                    if (startYear != null) {
                        addFact(facts, "education[" + educationIndex + "].startYear",
                                startYear, trimmedRaw, "Education",
                                educationDates.requiresReview() ? "LOW" : "HIGH",
                                educationDates.requiresReview());
                    }
                    String endYear = yearFromDateToken(educationDates.end());
                    if (endYear != null && !"Present".equalsIgnoreCase(educationDates.end())) {
                        addFact(facts, "education[" + educationIndex + "].graduationYear",
                                endYear, trimmedRaw, "Education",
                                educationDates.requiresReview() ? "LOW" : "MEDIUM", true);
                    }
                    recognized = true;
                }

                if (!recognized) {
                    while (facts.containsKey("education[" + educationSuggestionIndex + "].suggestion")) {
                        educationSuggestionIndex++;
                    }
                    addFact(facts, "education[" + educationSuggestionIndex++ + "].suggestion",
                            stripBullet(line), trimmedRaw, "Education", "LOW", true);
                }
            }

            if ("experience".equals(section)) {
                DateRange dates = dateRange(line);
                String lineWithoutDates = withoutDateRange(line);
                String entryLine = stripBullet(lineWithoutDates).replaceAll("[|–—-]+$", "").trim();
                Matcher roleAtCompany = ROLE_AT_COMPANY.matcher(entryLine);
                Matcher companyRole = COMPANY_ROLE.matcher(entryLine);
                String company = labelledValue(lineWithoutDates, "company(?: name)?|employer|organization");
                String role = labelledValue(lineWithoutDates, "job title|job role|role|title|position|designation");
                boolean structuredRole = false;

                String[] headerParts = Arrays.stream(entryLine.split("\\s*\\|\\s*"))
                        .map(String::trim).filter(part -> !part.isBlank()).toArray(String[]::new);
                ExperienceHeader header = headerParts.length == 3
                        ? parseThreePartExperienceHeader(facts, headerParts, trimmedRaw, experienceIndex)
                        : null;
                if (header != null) {
                    experienceIndex = header.index();
                    structuredRole = true;
                } else if (roleAtCompany.matches() && isLikelyRoleTitle(roleAtCompany.group(1))) {
                    experienceIndex = nextCombinedExperience(facts, experienceIndex);
                    addFact(facts, "experience[" + experienceIndex + "].roleTitle",
                            cleanRoleTitle(roleAtCompany.group(1)), trimmedRaw, "Work experience", "MEDIUM", true);
                    addFact(facts, "experience[" + experienceIndex + "].companyName",
                            stripBullet(roleAtCompany.group(2)), trimmedRaw, "Work experience", "MEDIUM", true);
                    structuredRole = true;
                } else if (companyRole.matches() && (isLikelyRoleTitle(companyRole.group(1))
                        || isLikelyRoleTitle(companyRole.group(2)))) {
                    String left = stripBullet(companyRole.group(1));
                    String right = stripBullet(companyRole.group(2));
                    String roleValue = isLikelyRoleTitle(left)
                            ? cleanRoleTitle(left)
                            : cleanRoleTitle(right);
                    String companyValue = isLikelyRoleTitle(left) ? right : left;
                    if (isLikelyLocation(companyValue))
                        companyValue = null;
                    experienceIndex = nextCombinedExperience(facts, experienceIndex);
                    addFact(facts, "experience[" + experienceIndex + "].roleTitle",
                            roleValue, trimmedRaw, "Work experience", "MEDIUM", true);
                    if (companyValue != null) {
                        addFact(facts, "experience[" + experienceIndex + "].companyName",
                                companyValue, trimmedRaw, "Work experience", "MEDIUM", true);
                    }
                    structuredRole = true;
                } else if (company != null || role != null) {
                    experienceIndex = nextExplicitExperience(facts, experienceIndex, company, role);
                    if (company != null) {
                        addFact(facts, "experience[" + experienceIndex + "].companyName",
                                stripBullet(company), trimmedRaw, "Work experience", "MEDIUM", true);
                    }
                    if (role != null) {
                        addFact(facts, "experience[" + experienceIndex + "].roleTitle",
                                cleanRoleTitle(role), trimmedRaw, "Work experience", "MEDIUM", true);
                    }
                    structuredRole = true;
                } else if (isLikelyRoleTitle(entryLine)) {
                    experienceIndex = nextRoleExperience(facts, experienceIndex);
                    addFact(facts, "experience[" + experienceIndex + "].roleTitle",
                            cleanRoleTitle(entryLine), trimmedRaw, "Work experience", "MEDIUM", true);
                    structuredRole = true;
                } else if (!startsWithBullet(trimmedRaw) && isLikelyCompanyHeading(entryLine)) {
                    experienceIndex = nextCompanyExperience(facts, experienceIndex);
                    addFact(facts, "experience[" + experienceIndex + "].companyName",
                            entryLine, trimmedRaw, "Work experience", "MEDIUM", true);
                    structuredRole = true;
                }

                String technologies = labelledValue(
                        lineWithoutDates, "technologies|technology|tech stack|tools|skills");
                if (technologies != null) {
                    if (experienceIndex < 0)
                        experienceIndex = nextExperienceIndex(facts);
                    appendFact(facts, "experience[" + experienceIndex + "].technologies",
                            technologies, trimmedRaw, "Work experience", "MEDIUM");
                }

                String responsibilities = labelledValue(
                        lineWithoutDates, "description|responsibilities|highlights|leadership|projects");
                if (responsibilities != null && experienceIndex >= 0) {
                    appendFact(facts, "experience[" + experienceIndex + "].responsibilities",
                            responsibilities, trimmedRaw, "Work experience", "MEDIUM");
                } else if (technologies == null && !structuredRole && dates == null
                        && !isDateOnlyLine(line) && experienceIndex >= 0) {
                    appendFact(facts, "experience[" + experienceIndex + "].responsibilities",
                            stripBullet(line), trimmedRaw, "Work experience", "MEDIUM");
                }

                if (dates != null && experienceIndex >= 0) {
                    addFact(facts, "experience[" + experienceIndex + "].startDate",
                            dates.start(), trimmedRaw, "Work experience",
                            dates.requiresReview() ? "LOW" : "HIGH", dates.requiresReview());
                    addFact(facts, "experience[" + experienceIndex + "].endDate",
                            dates.end(), trimmedRaw, "Work experience",
                            dates.requiresReview() ? "LOW" : "HIGH", dates.requiresReview());
                }
            }

            if ("skills".equals(section) && !isDateOnlyLine(line)) {
                for (String skill : skillDictionary) {
                    if (containsWholePhrase(line, skill) && seenSkills.add(normalize(skill))) {
                        addFact(facts, "skills[" + skillIndex++ + "]", skill, trimmedRaw,
                                "Skills", "HIGH", false);
                    }
                }
                for (String suggestion : extractSkillSuggestions(line, seenSkills)) {
                    if (seenSkillSuggestions.add(normalize(suggestion))) {
                        addFact(facts, "skills[" + skillIndex++ + "].suggestion",
                                suggestion, trimmedRaw, "Skills", "LOW", true);
                    }
                }
            }

            if ("projects".equals(section)) {
                String title = labelledValue(line, "projects?|project(?: name| title)?|title");
                String description = labelledValue(
                        line, "project description|description|summary|details|leadership");
                String technologies = labelledValue(line, "technologies|technology|tech stack|tools|skills");
                if (technologies != null) {
                    if (projectIndex < 0)
                        projectIndex = 0;
                    appendFact(facts, "projects[" + projectIndex + "].technologies",
                            technologies, trimmedRaw, "Projects", "MEDIUM");
                } else if (title != null) {
                    if (projectIndex < 0)
                        projectIndex = 0;
                    else if (facts.containsKey("projects[" + projectIndex + "].title"))
                        projectIndex++;
                    addFact(facts, "projects[" + projectIndex + "].title",
                            title, trimmedRaw, "Projects", "MEDIUM", true);
                    projectBlockHasTitle = true;
                } else if (description != null) {
                    if (projectIndex < 0)
                        projectIndex = 0;
                    appendFact(facts, "projects[" + projectIndex + "].description",
                            description, trimmedRaw, "Projects", "LOW");
                } else if (!isDateOnlyLine(line)) {
                    if (!projectBlockHasTitle || projectIndex < 0) {
                        projectIndex++;
                        addFact(facts, "projects[" + projectIndex + "].title",
                                stripBullet(line), trimmedRaw, "Projects", "LOW", true);
                        projectBlockHasTitle = true;
                    } else {
                        appendFact(facts, "projects[" + projectIndex + "].description",
                                stripBullet(line), trimmedRaw, "Projects", "LOW");
                    }
                }
            }

            if ("certifications".equals(section) && !isDateOnlyLine(line)) {
                addFact(facts, "certifications[" + certificationIndex++ + "]",
                        stripBullet(line), trimmedRaw, "Certifications", "LOW", true);
            }
            if ("achievements".equals(section) && !isDateOnlyLine(line)) {
                addFact(facts, "achievements[" + achievementIndex++ + "]",
                        stripBullet(line), trimmedRaw, "Achievements", "LOW", true);
            }
            if ("leadership".equals(section) && !isDateOnlyLine(line)) {
                addFact(facts, "leadership[" + leadershipIndex++ + "]",
                        stripBullet(line), trimmedRaw, "Leadership", "LOW", true);
            }
            if ("extracurricular".equals(section) && !isDateOnlyLine(line)) {
                addFact(facts, "extracurricular[" + extracurricularIndex++ + "]",
                        stripBullet(line), trimmedRaw, "Extracurricular activities", "LOW", true);
            }
            if ("interests".equals(section) && !isDateOnlyLine(line)) {
                addFact(facts, "interests[" + interestIndex++ + "]",
                        stripBullet(line), trimmedRaw, "Interests", "LOW", true);
            }
        }

        addNameFact(facts, lines);
        for (String path : List.of("personal.fullName", "personal.email", "personal.phone",
                "personal.linkedInUrl", "personal.githubUrl", "personal.portfolioUrl")) {
            if (facts.values().stream().noneMatch(fact -> path.equals(fact.path()))) {
                facts.put(path, new ResumeTypes.ReviewField(
                        path, "", "", "Not found in extracted text", "NOT_FOUND", "NOT_FOUND", true));
            }
        }
        return List.copyOf(facts.values());
    }

    private static String normalizeResumeText(String text) {
        String[] lines = text.replace("\r\n", "\n").replace('\r', '\n').replace('\u00A0', ' ').split("\n", -1);
        List<String> normalized = new ArrayList<>(lines.length);
        int blankLines = 0;
        for (String line : lines) {
            String clean = line.replaceAll("[\\t\\x0B\\f ]+", " ").trim();
            if (clean.isBlank()) {
                if (blankLines < 2)
                    normalized.add("");
                blankLines++;
            } else {
                normalized.add(clean);
                blankLines = 0;
            }
        }
        return String.join("\n", normalized).trim();
    }

    private static InlineSection inlineSection(String line, String activeSection) {
        Matcher matcher = Pattern.compile("^(.+?)\\s*[:\\-]\\s*(\\S.*)$").matcher(line);
        if (!matcher.matches())
            return null;
        String label = stripBullet(matcher.group(1)).replaceAll("[:\\-]+$", "")
                .replaceAll("\\s+", " ").trim().toLowerCase(Locale.ROOT);
        if (("experience".equals(activeSection) || "projects".equals(activeSection))
                && label.matches(
                        "(technologies|technology|tech stack|tools|skills|leadership|projects|description|responsibilities|highlights|summary|details|title|role|company|position)")) {
            return null;
        }
        if ("skills".equals(activeSection)
                && label.matches(
                        "(languages|programming languages|tools|technologies|tech stack|frameworks|libraries|databases|skills|core skills|technical skills)")) {
            return null;
        }
        String section = sectionForHeading(label);
        return section == null ? null : new InlineSection(section, matcher.group(2).trim());
    }

    private static List<String> extractSkillSuggestions(String line, Set<String> seenSkills) {
        String cleaned = stripBullet(line);
        if (cleaned.isBlank()
                || cleaned.toLowerCase(Locale.ROOT).contains("mailto:")
                || EMAIL_PATTERN.matcher(cleaned).find()
                || URL_PATTERN.matcher(cleaned).find()
                || DATE_RANGE_PATTERN.matcher(cleaned).find()) {
            return List.of();
        }

        // Strip short category prefixes like "Architecture & Concepts:" or "Frameworks
        // & Libraries:"
        int colonIndex = cleaned.indexOf(':');
        if (colonIndex > 0 && colonIndex <= 45) {
            String prefix = cleaned.substring(0, colonIndex).trim();
            if (!prefix.matches(".*\\d{4}.*") && prefix.split("\\s+").length <= 5) {
                cleaned = cleaned.substring(colonIndex + 1).trim();
            }
        }
        if (cleaned.isBlank())
            return List.of();

        // Reject long sentence-like descriptions without list separators
        if (!cleaned.contains(",") && !cleaned.contains("|") && !cleaned.contains(";")
                && (cleaned.length() > 45 || cleaned.endsWith("."))) {
            return List.of();
        }

        List<String> suggestions = new ArrayList<>();
        for (String rawToken : cleaned.split("[,;|•]+")) {
            String token = rawToken.trim()
                    .replaceAll("^[\\-–—]+", "")
                    .replaceAll("(?<!\\bNode|\\bNext|\\bVue|\\bNuxt|\\bExpress|\\bReact|\\bSocket)[.]+$", "")
                    .trim();
            if (isValidSkillSuggestion(token, seenSkills)) {
                suggestions.add(token);
            }
        }
        return suggestions;
    }

    private static boolean isValidSkillSuggestion(String token, Set<String> seenSkills) {
        if (token.length() < 2 || token.length() > 40)
            return false;
        String normalized = normalize(token);
        if (seenSkills.contains(normalized))
            return false;
        if (token.split("\\s+").length > 4)
            return false;
        if (token.contains(":") || token.contains("http") || token.contains("mailto")
                || EMAIL_PATTERN.matcher(token).find() || URL_PATTERN.matcher(token).find()
                || DATE_RANGE_PATTERN.matcher(token).find()
                || EXPERIENCE_ACTION_LINE_PATTERN.matcher(token).find()) {
            return false;
        }
        if (sectionForHeading(token) != null)
            return false;
        if (token.matches(".*\\((?:19|20|21)\\d{2}.*\\).*"))
            return false;
        return token.matches("(?iu)[\\p{L}\\p{N}.+#][\\p{L}\\p{N}\\s.+/#&()-]{0,39}");
    }

    private static DateRange dateRange(String line) {
        Matcher matcher = DATE_RANGE_PATTERN.matcher(line);
        if (!matcher.find())
            return null;
        String start = normalizeEmploymentDate(matcher.group("start"));
        String end = normalizeEmploymentDate(matcher.group("end"));
        if (start == null || end == null)
            return null;
        boolean requiresReview = start.matches(YEAR_PATTERN) || end.matches(YEAR_PATTERN);
        return new DateRange(start, end, requiresReview);
    }

    private static String withoutDateRange(String value) {
        return DATE_RANGE_PATTERN.matcher(value).replaceAll(" ").replaceAll("\\s{2,}", " ").trim();
    }

    private static String yearFromDateToken(String value) {
        return value != null && value.matches("(?:(?:19|20|21)\\d{2})(?:-(?:0[1-9]|1[0-2]))?")
                ? value.substring(0, 4)
                : null;
    }

    private static String normalizeEmploymentDate(String value) {
        String clean = value.trim();
        if (clean.matches("(?i)(present|current|now)"))
            return "Present";

        Matcher namedMonth = Pattern.compile("(?i)^(" + MONTH_NAME_PATTERN + ")\\.?\\s+((?:19|20|21)\\d{2})$")
                .matcher(clean);
        if (namedMonth.matches()) {
            int month = monthNumber(namedMonth.group(1));
            return month == 0 ? null : namedMonth.group(2) + "-" + String.format(Locale.ROOT, "%02d", month);
        }

        Matcher numericDate = Pattern.compile(
                "^(?:(\\d{4})\\s*[/.-]\\s*(\\d{1,2})|(\\d{1,2})\\s*[/.-]\\s*(\\d{4}))$")
                .matcher(clean);
        if (numericDate.matches()) {
            String year = numericDate.group(1) != null ? numericDate.group(1) : numericDate.group(4);
            String monthValue = numericDate.group(2) != null ? numericDate.group(2) : numericDate.group(3);
            int month = Integer.parseInt(monthValue);
            return year + "-" + String.format(Locale.ROOT, "%02d", month);
        }
        return clean.matches(YEAR_PATTERN) ? clean : null;
    }

    private static int monthNumber(String monthName) {
        return switch (monthName.substring(0, 3).toLowerCase(Locale.ROOT)) {
            case "jan" -> 1;
            case "feb" -> 2;
            case "mar" -> 3;
            case "apr" -> 4;
            case "may" -> 5;
            case "jun" -> 6;
            case "jul" -> 7;
            case "aug" -> 8;
            case "sep" -> 9;
            case "oct" -> 10;
            case "nov" -> 11;
            case "dec" -> 12;
            default -> 0;
        };
    }

    private static String cleanInstitution(String value) {
        return value
                .replaceAll("(?i)\\s*[,|–—-]?\\s*(?:19|20|21)\\d{2}(?:\\s*[-–—to]+\\s*(?:19|20|21)\\d{2})?\\s*$", "")
                .trim();
    }

    private static String fieldOfStudyFromDegree(String line) {
        Matcher degree = DEGREE_PATTERN.matcher(line);
        if (!degree.find())
            return null;
        String suffix = line.substring(degree.end()).trim();
        if (suffix.matches("(?i)^(?:CGPA|GPA|grade|percentage|location|graduation year)\\b.*"))
            return null;
        if (suffix.matches("(?i)^in\\b.*"))
            suffix = suffix.replaceFirst("(?i)^in\\s+", "");
        else if (suffix.startsWith("(")) {
            int closing = suffix.indexOf(')');
            if (closing < 0)
                return null;
            suffix = suffix.substring(1, closing).trim();
        } else if (suffix.matches("^[,\\-–—:].*")) {
            suffix = suffix.replaceFirst("^[,\\-–—:]\\s*", "");
        } else {
            return null;
        }
        String field = suffix.split("[,;|]", 2)[0].trim();
        return field.isBlank() ? null : field;
    }

    private static String gradeFromEducation(String line) {
        Matcher labelled = Pattern.compile(
                "(?i)\\b(?:CGPA|GPA)\\s*[:=]?\\s*(\\d{1,2}(?:\\.\\d+)?(?:\\s*/\\s*\\d{1,2}(?:\\.\\d+)?)?)")
                .matcher(line);
        if (labelled.find())
            return labelled.group(1).replaceAll("\\s*/\\s*", "/");
        Matcher trailingLabel = Pattern.compile("(?i)\\b(\\d{1,2}(?:\\.\\d+)?\\s*(?:CGPA|GPA))\\b").matcher(line);
        if (trailingLabel.find())
            return trailingLabel.group(1).trim();
        Matcher percentage = Pattern.compile("\\b(\\d{1,3}(?:\\.\\d+)?\\s*%)").matcher(line);
        return percentage.find() ? percentage.group(1).replaceAll("\\s+", "") : null;
    }

    private static int nextIndexedField(Map<String, ResumeTypes.ReviewField> facts,
            String category, int index, String field) {
        if (index < 0 || facts.containsKey(category + "[" + index + "]." + field))
            return index + 1;
        return index;
    }

    private static int nextCombinedExperience(Map<String, ResumeTypes.ReviewField> facts, int index) {
        if (index < 0 || hasExperienceField(facts, index, "companyName")
                || hasExperienceField(facts, index, "roleTitle"))
            return index + 1;
        return index;
    }

    private static int nextExperienceIndex(Map<String, ResumeTypes.ReviewField> facts) {
        int nextIndex = 0;
        for (String path : facts.keySet()) {
            Matcher matcher = INDEXED_PATH.matcher(path);
            if (matcher.matches() && "experience".equals(matcher.group(1))) {
                nextIndex = Math.max(nextIndex, Integer.parseInt(matcher.group(2)) + 1);
            }
        }
        return nextIndex;
    }

    private static int nextCompanyExperience(Map<String, ResumeTypes.ReviewField> facts, int index) {
        if (index < 0)
            return 0;
        return hasExperienceField(facts, index, "companyName") ? index + 1 : index;
    }

    private static int nextRoleExperience(Map<String, ResumeTypes.ReviewField> facts, int index) {
        if (index < 0 || hasExperienceField(facts, index, "roleTitle"))
            return index + 1;
        return index;
    }

    private static int nextExplicitExperience(Map<String, ResumeTypes.ReviewField> facts, int index,
            String company, String role) {
        if (index < 0)
            return 0;
        if (company != null && hasExperienceField(facts, index, "companyName")
                || role != null && hasExperienceField(facts, index, "roleTitle"))
            return index + 1;
        return index;
    }

    private static void appendFact(Map<String, ResumeTypes.ReviewField> facts, String path, String value,
            String evidence, String section, String confidence) {
        ResumeTypes.ReviewField existing = facts.get(path);
        if (existing == null) {
            addFact(facts, path, value, evidence, section, confidence, true);
            return;
        }
        facts.put(path, new ResumeTypes.ReviewField(path,
                existing.value() + "\n" + value.trim(),
                existing.evidence() + "\n" + evidence.trim(), section, confidence, "REQUIRES_REVIEW", true));
    }

    private static void addContactFacts(Map<String, ResumeTypes.ReviewField> facts, String line) {
        Matcher email = EMAIL_PATTERN.matcher(line);
        if (email.find())
            addFact(facts, "personal.email", email.group(), line, "Contact details", "HIGH", false);

        Matcher phone = PHONE_PATTERN.matcher(line);
        while (phone.find()) {
            String value = phone.group().trim();
            long digits = value.chars().filter(Character::isDigit).count();
            if (digits >= 10 && digits <= 15) {
                addFact(facts, "personal.phone", value, line, "Contact details", "MEDIUM", true);
                break;
            }
        }

        Matcher url = URL_PATTERN.matcher(line);
        while (url.find()) {
            String value = normalizeUrl(url.group());
            String normalized = value.toLowerCase(Locale.ROOT);
            if (normalized.contains("linkedin.com/")) {
                if (!LINKEDIN_PROFILE_PATTERN.matcher(value).matches())
                    continue;
                addFact(facts, "personal.linkedInUrl", value, line, "Contact details", "MEDIUM", true);
            } else if (normalized.contains("github.com/")) {
                if (!GITHUB_PROFILE_PATTERN.matcher(value).matches())
                    continue;
                addFact(facts, "personal.githubUrl", value, line, "Contact details", "MEDIUM", true);
            } else {
                addFact(facts, "personal.portfolioUrl", value, line, "Contact details", "LOW", true);
            }
        }
    }

    private static String normalizeUrl(String raw) {
        String value = raw.replaceAll("[),.;]+$", "");
        String lower = value.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            value = "https://" + value;
        }
        return value;
    }

    private static void addNameFact(Map<String, ResumeTypes.ReviewField> facts, String[] lines) {
        if (facts.containsKey("personal.fullName"))
            return;
        int meaningfulLine = 0;
        for (String rawLine : lines) {
            String line = stripBullet(rawLine.trim());
            if (line.isBlank())
                continue;
            if (meaningfulLine >= 15)
                break;
            int position = meaningfulLine++;
            String headingSection = sectionForHeading(line);
            if (isMajorSection(headingSection) || isContactBoundaryHeading(line))
                break;
            if (EMAIL_PATTERN.matcher(line).find() || URL_PATTERN.matcher(line).find()
                    || PHONE_PATTERN.matcher(line).find() || CANDIDATE_ID_PATTERN.matcher(line).find()
                    || line.matches("(?i)^(resume|curriculum vitae|cv)$")
                    || headingSection != null || isInstitutionLine(line)
                    || isLikelyRole(line) || !NAME_PATTERN.matcher(line).matches())
                continue;

            addFact(facts, "personal.fullName", line, rawLine.trim(),
                    "Document header", position < 3 ? "MEDIUM" : "LOW", true);
            return;
        }
    }

    private static void addFact(Map<String, ResumeTypes.ReviewField> facts, String path, String value,
            String evidence, String section, String confidence, boolean requiresReview) {
        if (value == null || value.isBlank() || evidence == null || evidence.isBlank())
            return;
        facts.putIfAbsent(path, new ResumeTypes.ReviewField(path, value.trim(), evidence.trim(), section,
                confidence, requiresReview ? "REQUIRES_REVIEW" : "EXTRACTED", requiresReview));
    }

    private static String sectionForHeading(String line) {
        String heading = stripBullet(line).replaceAll("[:\\-]+$", "")
                .replaceAll("\\s+", " ").trim().toLowerCase(Locale.ROOT);
        if (heading.matches("(resume|curriculum vitae|cv)"))
            return "other";
        if (heading.matches(
                "(education|educational background|education history|academic background|academics|qualifications)"))
            return "education";
        if (heading.matches(
                "(experience|work experience|work experiences|work history|employment history|career history|professional experience|professional background|employment|internships|internship experience|industrial experience)"))
            return "experience";
        if (heading.matches(
                "(skills|technical skills|core skills|technical expertise|competencies|technologies|tech stack|skills & technologies|technical skills & tools|skills & interests|technical skills & interests)"))
            return "skills";
        if (heading.matches(
                "(projects|selected projects|personal projects|academic projects|key projects|technical projects|major projects)"))
            return "projects";
        if (heading.matches(
                "(certification|certifications|certificate|certificates|licenses|licenses & certifications|certifications & courses|courses & certifications)"))
            return "certifications";
        if (heading.matches(
                "(awards|honors|honours|achievements|accomplishments|awards & achievements|awards and achievements|honors & awards|honours & awards)"))
            return "achievements";
        if (heading.matches(
                "(leadership|leadership experience|leadership & activities|leadership and activities|leadership / activities|activities & leadership|activities and leadership|positions of responsibility|position of responsibility|por|volunteering|volunteer experience|leadership / extracurricular activities|leadership and extracurricular activities|leadership & extracurricular activities|extracurricular activities / leadership)"))
            return "leadership";
        if (heading.matches(
                "(extracurricular|extra-curricular|extracurricular activities|activities|community involvement)"))
            return "extracurricular";
        if (heading.matches("(interests|personal interests|hobbies)"))
            return "interests";
        if (heading.matches(
                "(summary|professional summary|profile|objective|career objective|about me|personal details|contact|contact details|publications|research|languages|references)"))
            return "other";
        return null;
    }

    private static boolean isMajorSection(String section) {
        return section != null && Set.of("education", "experience", "skills", "projects", "certifications",
                "achievements", "leadership", "extracurricular", "interests").contains(section);
    }

    private static boolean isContactBoundaryHeading(String line) {
        Matcher inlineHeading = Pattern.compile("^(.+?)\\s*[:\\-]\\s*\\S.*$").matcher(line);
        String heading = inlineHeading.matches() ? inlineHeading.group(1) : line;
        heading = stripBullet(heading).replaceAll("[:\\-]+$", "")
                .replaceAll("\\s+", " ").trim().toLowerCase(Locale.ROOT);
        return heading.matches(
                "(summary|professional summary|profile|objective|career objective|about me|publications|research|languages|references)");
    }

    private static ExperienceHeader parseThreePartExperienceHeader(
            Map<String, ResumeTypes.ReviewField> facts, String[] parts, String evidence, int currentIndex) {
        int roleIndex = -1;
        for (int index = 0; index < parts.length; index++) {
            if (isLikelyRoleTitle(parts[index])) {
                roleIndex = index;
                break;
            }
        }
        if (roleIndex < 0)
            return null;
        int companyIndex = roleIndex == 0 ? 1 : 0;
        if (roleIndex == 2 && isLikelyLocation(parts[companyIndex]))
            companyIndex = 1;
        String company = parts[companyIndex];
        if (companyIndex == roleIndex || isLikelyLocation(company))
            return null;
        int index = nextCombinedExperience(facts, currentIndex);
        addFact(facts, "experience[" + index + "].roleTitle",
                cleanRoleTitle(parts[roleIndex]), evidence, "Work experience", "MEDIUM", true);
        addFact(facts, "experience[" + index + "].companyName",
                company, evidence, "Work experience", "MEDIUM", true);
        return new ExperienceHeader(index);
    }

    private static boolean isLikelyLocation(String value) {
        String candidate = value.trim();
        return candidate.matches("(?iu)(remote|hybrid|on[- ]site|onsite|work from home|wfh|"
                + "[\\p{L} .'-]+,\\s*(?:India|United States|USA|United Kingdom|UK|Canada|Australia|"
                + "Germany|France|Singapore|Ireland|Netherlands|UAE|Dubai|"
                + "Andhra Pradesh|Assam|Bihar|Chhattisgarh|Delhi|Goa|Gujarat|Haryana|Himachal Pradesh|"
                + "Jharkhand|Karnataka|Kerala|Madhya Pradesh|Maharashtra|Odisha|Orissa|Punjab|Rajasthan|"
                + "Tamil Nadu|Telangana|Uttar Pradesh|Uttarakhand|West Bengal|"
                + "California|New York|Texas|Washington|Massachusetts|Illinois|(?-i:[A-Z]{2})))");
    }

    private static String labelledValue(String line, String labels) {
        Matcher matcher = Pattern.compile("(?i)^\\s*(?:" + labels + ")\\s*[:\\-]\\s*(.+?)\\s*$").matcher(line);
        return matcher.matches() ? matcher.group(1).trim() : null;
    }

    private static boolean isInstitutionLine(String line) {
        return line.matches("(?i).*(university|institute|college|school|IIT|IIM|BITS|NIT|IIIT|polytechnic|academy).*");
    }

    private static boolean isLikelyRole(String line) {
        return line.matches(
                "(?i).*(\\bengineer\\b|\\bdeveloper\\b|\\bdesigner\\b|\\bmanager\\b|\\banalyst\\b|\\bconsultant\\b|\\bintern\\b|\\bdirector\\b|\\blead\\b|\\bfounder\\b|\\bofficer\\b|\\bscientist\\b|\\barchitect\\b|\\bspecialist\\b|\\bexecutive\\b|\\bteacher\\b|\\bresearcher\\b|\\bassociate\\b|\\bpresident\\b).*");
    }

    private static String cleanRoleTitle(String value) {
        String cleaned = stripBullet(value).replaceAll("(?i)\\s+(?:certificate|certification)\\.?$", "").trim();
        return cleaned.matches("(?i)^(?:certificate|certification|certificates|certifications)$")
                ? ""
                : cleaned;
    }

    private static boolean isLikelyRoleTitle(String value) {
        String candidate = cleanRoleTitle(value);
        return candidate.length() <= 100 && candidate.split("\\s+").length <= 8
                && !candidate.matches(".*[.!?;:].*")
                && !EXPERIENCE_ACTION_LINE_PATTERN.matcher(candidate).find()
                && isLikelyRole(candidate);
    }

    private static boolean isLikelyCompanyHeading(String line) {
        String candidate = stripBullet(line).trim();
        return candidate.length() >= 2 && candidate.length() <= 100
                && candidate.split("\\s+").length <= 7
                && !candidate.endsWith(".")
                && !candidate.contains("%")
                && !candidate.contains(":")
                && !EMAIL_PATTERN.matcher(candidate).find()
                && !URL_PATTERN.matcher(candidate).find()
                && !PHONE_PATTERN.matcher(candidate).find()
                && !CANDIDATE_ID_PATTERN.matcher(candidate).find()
                && sectionForHeading(candidate) == null
                && !isLikelyRoleTitle(candidate)
                && !EXPERIENCE_ACTION_LINE_PATTERN.matcher(candidate).find()
                && !isLikelyLocation(candidate)
                && candidate.matches("(?iu)[\\p{L}\\p{N}][\\p{L}\\p{N}&'’.,() /-]{1,99}");
    }

    private static boolean startsWithBullet(String rawLine) {
        return rawLine.matches("^(?:[•*▪◦‣]|[-–—]\\s+).*");
    }

    private static boolean isStandaloneLinkLine(String line) {
        return STANDALONE_LINK_LINE_PATTERN.matcher(line).matches();
    }

    private static boolean isDateOnlyLine(String line) {
        return line.matches("(?i)^[\\d\\s./|–—-]+(?:present|current|now)?$");
    }

    private static boolean hasExperienceField(Map<String, ResumeTypes.ReviewField> facts, int index, String field) {
        return facts.containsKey("experience[" + index + "]." + field);
    }

    private static boolean containsWholePhrase(String text, String phrase) {
        return Pattern.compile("(?iu)(?<![\\p{L}\\p{N}])" + Pattern.quote(phrase)
                + "(?![\\p{L}\\p{N}])").matcher(text).find();
    }

    private static String stripBullet(String value) {
        return value.replaceFirst("^[\\s•*▪◦‣\\-–—]+", "").trim();
    }

    private ResumeTypes.Extraction toExtraction(List<ResumeTypes.ReviewField> facts) {
        String fullName = value(facts, "personal.fullName");
        String email = value(facts, "personal.email");
        String phone = value(facts, "personal.phone");
        String linkedIn = value(facts, "personal.linkedInUrl");
        String github = value(facts, "personal.githubUrl");
        String portfolio = value(facts, "personal.portfolioUrl");
        List<Map.Entry<Integer, Map<String, String>>> educationGroups = groupedValues(facts, "education");
        List<ResumeTypes.Education> education = educationGroups.stream().map(group ->
                new ResumeTypes.Education(group.getValue().get("institutionName"), group.getValue().get("degree"),
                        group.getValue().get("fieldOfStudy"), group.getValue().get("startYear"),
                        group.getValue().get("graduationYear"), group.getValue().get("grade"),
                        group.getValue().get("location"))).toList();
        List<Map.Entry<Integer, Map<String, String>>> experienceGroups = groupedValues(facts, "experience");
        List<ResumeTypes.Experience> experiences = experienceGroups.stream().map(group -> {
            Map<String, String> fields = group.getValue();
            String endDate = fields.get("endDate");
            boolean current = endDate != null && endDate.toLowerCase(Locale.ROOT).contains("present");
            String description = joinValues(fields.get("responsibilities"), fields.get("achievements"),
                    fields.get("technologies"));
            return new ResumeTypes.Experience(fields.get("companyName"), fields.get("roleTitle"), description,
                    fields.get("startDate"), current ? null : endDate, current);
        }).toList();
        List<String> skills = simpleIndexedValues(facts, "skills");
        List<String> projects = projectValues(facts);
        List<String> certifications = simpleIndexedValues(facts, "certifications");
        List<String> achievements = simpleIndexedValues(facts, "achievements");
        Integer graduationYear = parseYear(education.isEmpty() ? null : education.get(0).graduationYear());
        ResumeTypes.Education primaryEducation = education.isEmpty() ? null : education.get(0);
        return new ResumeTypes.Extraction(fullName, email, phone, linkedIn, github, portfolio,
                primaryEducation == null ? null : primaryEducation.institutionName(),
                primaryEducation == null ? null : primaryEducation.degree(),
                primaryEducation == null ? null : primaryEducation.fieldOfStudy(),
                graduationYear, skills, experiences, projects, certifications, achievements,
                education, facts);
    }

    static boolean validPath(String path) {
        if (path == null || PERSONAL_PATH.matcher(path).matches())
            return path != null;
        Matcher matcher = INDEXED_PATH.matcher(path);
        if (!matcher.matches())
            return false;
        String category = matcher.group(1);
        String field = matcher.group(3);
        return Integer.parseInt(matcher.group(2)) <= 999
                && INDEXED_FIELDS.get(category).contains(field == null ? "" : field);
    }

    private static List<Map.Entry<Integer, Map<String, String>>> groupedValues(
            List<ResumeTypes.ReviewField> facts, String category) {
        TreeMap<Integer, Map<String, String>> groups = new TreeMap<>();
        Pattern pattern = Pattern.compile("^" + Pattern.quote(category) + "\\[(\\d{1,3})\\]\\.([A-Za-z]+)$");
        for (ResumeTypes.ReviewField fact : facts) {
            Matcher matcher = pattern.matcher(fact.path());
            if (!matcher.matches() || fact.value().isBlank() || "NOT_FOUND".equals(fact.extractionStatus()))
                continue;
            groups.computeIfAbsent(Integer.parseInt(matcher.group(1)), ignored -> new LinkedHashMap<>())
                    .putIfAbsent(matcher.group(2), fact.value());
        }
        return groups.entrySet().stream().map(entry -> Map.entry(entry.getKey(), entry.getValue())).toList();
    }

    private static List<String> simpleIndexedValues(List<ResumeTypes.ReviewField> facts, String category) {
        Pattern pattern = Pattern.compile("^" + Pattern.quote(category) + "\\[(\\d{1,3})\\]$");
        TreeMap<Integer, String> values = new TreeMap<>();
        for (ResumeTypes.ReviewField fact : facts) {
            Matcher matcher = pattern.matcher(fact.path());
            if (matcher.matches() && !fact.value().isBlank()
                    && !"NOT_FOUND".equals(fact.extractionStatus())) {
                values.putIfAbsent(Integer.parseInt(matcher.group(1)), fact.value());
            }
        }
        return distinctNormalized(values.values().stream().toList());
    }

    private static List<String> projectValues(List<ResumeTypes.ReviewField> facts) {
        List<String> projects = groupedValues(facts, "projects").stream().map(Map.Entry::getValue)
                .map(fields -> joinValues(fields.get("title"), fields.get("description"),
                        fields.get("technologies"), fields.get("contributions"), fields.get("achievements")))
                .filter(value -> !value.isBlank()).toList();
        return distinctNormalized(projects);
    }

    private static List<String> distinctNormalized(List<String> values) {
        LinkedHashMap<String, String> unique = new LinkedHashMap<>();
        for (String value : values) {
            if (value != null && !value.isBlank())
                unique.putIfAbsent(normalize(value), value.trim());
        }
        return List.copyOf(unique.values());
    }

    private static String value(List<ResumeTypes.ReviewField> facts, String path) {
        return facts.stream().filter(fact -> path.equals(fact.path()))
                .filter(fact -> !"NOT_FOUND".equals(fact.extractionStatus()) && !fact.value().isBlank())
                .map(ResumeTypes.ReviewField::value).findFirst().orElse(null);
    }

    private static Integer parseYear(String value) {
        if (value == null || !value.trim().matches("(19|20|21)\\d{2}"))
            return null;
        try {
            return Integer.valueOf(value.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static String joinValues(String... values) {
        return java.util.Arrays.stream(values).filter(value -> value != null && !value.isBlank())
                .distinct().reduce((left, right) -> left + "\n" + right).orElse("");
    }

    private ResumeRow resumeRow(UUID resumeId, UUID userId) {
        List<ResumeRow> rows = jdbc.query("""
                SELECT id, stored_filename, extracted_json::text, parse_status
                FROM user_resume WHERE id=? AND user_id=?
                """, (rs, row) -> new ResumeRow(rs.getObject("id", UUID.class),
                rs.getString("stored_filename"), rs.getString("extracted_json"), rs.getString("parse_status")),
                resumeId, userId);
        if (rows.isEmpty())
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resume was not found.");
        return rows.get(0);
    }

    private ResumeTypes.ResumeResponse mapResume(java.sql.ResultSet rs) throws java.sql.SQLException {
        ResumeTypes.Extraction extraction = readExtraction(rs.getString("extracted_json"));
        return new ResumeTypes.ResumeResponse(rs.getObject("id", UUID.class),
                rs.getString("original_filename"), rs.getString("mime_type"),
                rs.getLong("file_size"), rs.getString("parse_status"),
                rs.getString("parse_message"), rs.getString("review_status"),
                rs.getObject("approved_at", OffsetDateTime.class), extraction,
                rs.getObject("created_at", OffsetDateTime.class));
    }

    private ResumeTypes.Extraction readExtraction(String json) {
        if (json == null || json.isBlank() || "{}".equals(json))
            return null;
        try {
            return objectMapper.readValue(json, ResumeTypes.Extraction.class);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Could not decode the stored resume extraction.", ex);
        }
    }

    private static String normalize(String value) {
        return value == null ? "" : value.replaceAll("\\s+", " ").trim().toLowerCase(Locale.ROOT);
    }

    private Path storageDirectory() {
        String configured = environment.getProperty("RESUME_STORAGE_DIR",
                environment.getProperty("resume.storage-dir", ""));
        Path path = configured.isBlank()
                ? Path.of(System.getProperty("java.io.tmpdir"), "founderreach-resumes")
                : Path.of(configured);
        try {
            Files.createDirectories(path);
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "Private resume storage is unavailable.", ex);
        }
        return path;
    }

    private record InlineSection(String section, String content) {
    }

    private record DateRange(String start, String end, boolean requiresReview) {
    }

    private record ExperienceHeader(int index) {
    }

    private record ResumeRow(UUID id, String storedFilename, String extractedJson, String parseStatus) {
    }

    private record ApprovedResume(Object profile, List<ResumeTypes.ReviewField> approvedFields) {
    }
}