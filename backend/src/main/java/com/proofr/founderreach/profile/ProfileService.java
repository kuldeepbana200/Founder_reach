package com.proofr.founderreach.profile;

import com.proofr.founderreach.auth.CurrentUserService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
public class ProfileService {
    private final CandidateProfileRepository repository;
    private final ObjectMapper objectMapper;
    private final CurrentUserService currentUserService;

    public ProfileService(CandidateProfileRepository repository, ObjectMapper objectMapper,
                          CurrentUserService currentUserService) {
        this.repository = repository;
        this.objectMapper = objectMapper;
        this.currentUserService = currentUserService;
    }

    @Transactional(readOnly = true)
    public ProfileResponse getProfile() {
        UUID userId = currentUserService.requireUser().getId();
        return repository.findFirstByUserIdOrderByCreatedAtDesc(userId)
                .map(profile -> ProfileResponse.from(profile, objectMapper)).orElse(null);
    }

    @Transactional
    public ProfileResponse saveProfile(ProfileRequest request) {
        validateExperiences(request);
        UUID userId = currentUserService.requireUser().getId();
        CandidateProfile profile = repository.findFirstByUserIdOrderByCreatedAtDesc(userId)
                .orElseGet(CandidateProfile::new);
        profile.setUserId(userId);
        try {
            String experience = objectMapper.writeValueAsString(
                    request.experiences() == null ? java.util.List.of() : request.experiences());
            String projects = request.projects() == null
                    ? null
                    : objectMapper.writeValueAsString(request.projects());
            String educationRecords = request.educations() == null
                    ? null
                    : objectMapper.writeValueAsString(request.educations());
            String skills = objectMapper.writeValueAsString(normalizeSkills(request.skills()));
            String interests = objectMapper.writeValueAsString(request.interests());
            String preferredRoles = objectMapper.writeValueAsString(request.preferredRoles());
            String preferredLocations = objectMapper.writeValueAsString(request.preferredLocations());
            profile.update(
                    request.displayName(),
                    request.institutionName(),
                    request.degree(),
                    request.fieldOfStudy(),
                    request.graduationYear(),
                    request.educationGrade(),
                    request.educationLocation(),
                    experience,
                    skills,
                    interests,
                    preferredRoles,
                    preferredLocations);
            profile.updateSupplementalProfileData(projects, educationRecords);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Could not encode profile fields", ex);
        }
        return ProfileResponse.from(repository.save(profile), objectMapper);
    }

    private static List<String> normalizeSkills(List<String> skills) {
        LinkedHashMap<String, String> unique = new LinkedHashMap<>();
        for (String skill : skills) {
            if (skill == null) continue;
            String trimmed = skill.trim();
            if (!trimmed.isEmpty()) unique.putIfAbsent(trimmed.toLowerCase(Locale.ROOT), trimmed);
        }
        return new ArrayList<>(unique.values());
    }

    private static void validateExperiences(ProfileRequest request) {
        if (request.experiences() == null) return;
        for (WorkExperienceRequest experience : request.experiences()) {
            if (experience.currentRole() && experience.endDate() != null && !experience.endDate().isBlank()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A current role should not have an end date.");
            }
            if (!experience.currentRole() && (experience.endDate() == null || experience.endDate().isBlank())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Add an end month or mark the role as current.");
            }
            if (experience.endDate() != null && !experience.endDate().isBlank()
                    && experience.endDate().compareTo(experience.startDate()) < 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "An experience end month cannot be before its start month.");
            }
        }
    }
}
