package com.proofr.founderreach.resume;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public final class ResumeTypes {
    private ResumeTypes() {}

    public record Experience(String companyName, String roleTitle, String description,
                             String startDate, String endDate, boolean currentRole) {}

    public record Education(String institutionName, String degree, String fieldOfStudy,
                            String startYear, String graduationYear, String grade, String location) {}

    public record ReviewField(String path, String value, String evidence, String section,
                              String confidence, String extractionStatus, boolean requiresReview) {}

    public record Extraction(String fullName, String email, String phone, String linkedInUrl,
                             String githubUrl, String portfolioUrl, String institutionName,
                             String degree, String fieldOfStudy, Integer graduationYear,
                             List<String> skills, List<Experience> experiences,
                             List<String> projects, List<String> certifications,
                             List<String> achievements, List<Education> educationRecords,
                             List<ReviewField> reviewFields) {}

    public record ResumeResponse(UUID id, String originalFilename, String mimeType, long fileSize,
                                 String parseStatus, String parseMessage, String reviewStatus,
                                 OffsetDateTime approvedAt, Extraction extraction,
                                 OffsetDateTime createdAt) {}

    public record AttachmentAvailability(boolean available, String message) {}
}
