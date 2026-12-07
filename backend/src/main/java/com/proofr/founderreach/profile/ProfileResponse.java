package com.proofr.founderreach.profile;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

public record ProfileResponse(
        UUID id,
        String displayName,
        String institutionName,
        String degree,
        String fieldOfStudy,
        Integer graduationYear,
        String educationGrade,
        String educationLocation,
        List<EducationRequest> educations,
        List<String> skills,
        List<String> interests,
        List<String> preferredRoles,
        List<String> preferredLocations,
        List<WorkExperienceRequest> experiences,
        List<ProjectRequest> projects,
        String legacyEducation,
        String legacyExperience) {

    public static ProfileResponse from(CandidateProfile profile, ObjectMapper objectMapper) {
        return new ProfileResponse(profile.getId(), profile.getDisplayName(), profile.getInstitutionName(),
                profile.getDegree(), profile.getFieldOfStudy(), profile.getGraduationYear(),
                profile.getEducationGrade() == null ? "" : profile.getEducationGrade(),
                profile.getEducationLocation() == null ? "" : profile.getEducationLocation(),
                readEducations(profile, objectMapper),
                readList(profile.getSkills(), objectMapper), readList(profile.getInterests(), objectMapper),
                readList(profile.getPreferredRoles(), objectMapper), readList(profile.getPreferredLocations(), objectMapper),
                readExperiences(profile.getExperience(), objectMapper), readProjects(profile.getProjects(), objectMapper),
                profile.getLegacyEducation(), profile.getLegacyExperience());
    }

    private static List<String> readList(String value, ObjectMapper mapper) {
        if (value == null || value.isBlank()) return List.of();
        try {
            return mapper.readValue(value, new TypeReference<>() {});
        } catch (JsonProcessingException ignored) {
            return Arrays.stream(value.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
        }
    }

    private static List<WorkExperienceRequest> readExperiences(String value, ObjectMapper mapper) {
        if (value == null || value.isBlank()) return List.of();
        try {
            return mapper.readValue(value, new TypeReference<>() {});
        } catch (JsonProcessingException ignored) {
            return List.of();
        }
    }

    private static List<ProjectRequest> readProjects(String value, ObjectMapper mapper) {
        if (value == null || value.isBlank()) return List.of();
        try {
            return mapper.readValue(value, new TypeReference<>() {});
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Could not decode profile projects", ex);
        }
    }

    private static List<EducationRequest> readEducations(CandidateProfile profile, ObjectMapper mapper) {
        String value = profile.getEducationRecords();
        if (value != null && !value.isBlank()) {
            try {
                return mapper.readValue(value, new TypeReference<>() {});
            } catch (JsonProcessingException ex) {
                throw new IllegalStateException("Could not decode profile education records", ex);
            }
        }
        if (profile.getInstitutionName() == null && profile.getDegree() == null
                && profile.getFieldOfStudy() == null)
            return List.of();
        Integer graduationYear = profile.getGraduationYear();
        return List.of(new EducationRequest(profile.getInstitutionName(), profile.getDegree(),
                profile.getFieldOfStudy(), null, graduationYear == null ? null : graduationYear.toString(),
                profile.getEducationGrade(), profile.getEducationLocation()));
    }
}
