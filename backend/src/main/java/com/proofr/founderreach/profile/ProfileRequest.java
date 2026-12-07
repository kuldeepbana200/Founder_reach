package com.proofr.founderreach.profile;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

public record ProfileRequest(
        @NotBlank(message = "Enter your full name.") @Size(max = 160) String displayName,
        @NotBlank(message = "Enter your college or university.") @Size(max = 240) String institutionName,
        @NotBlank(message = "Enter your degree or program.") @Size(max = 120) String degree,
        @NotBlank(message = "Enter your field of study.") @Size(max = 160) String fieldOfStudy,
        @NotNull(message = "Enter your graduation year.") @Min(1950) @Max(2100) Integer graduationYear,
        @Size(max = 80) String educationGrade,
        @Size(max = 200) String educationLocation,
        @Size(max = 10) List<@Valid EducationRequest> educations,
        @NotEmpty(message = "Add at least one skill.") @Size(max = 30, message = "A profile can include up to 30 skills.")
                List<@NotBlank(message = "Remove empty skills.") @Size(max = 80) String> skills,
        @NotEmpty @Size(max = 20) List<@NotBlank @Size(max = 80) String> interests,
        @NotEmpty @Size(max = 20) List<@NotBlank @Size(max = 100) String> preferredRoles,
        @NotEmpty @Size(max = 20) List<@NotBlank @Size(max = 100) String> preferredLocations,
        @Size(max = 10) List<@Valid WorkExperienceRequest> experiences,
        @Size(max = 10) List<@Valid ProjectRequest> projects) {
}
