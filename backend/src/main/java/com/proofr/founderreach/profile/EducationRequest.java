package com.proofr.founderreach.profile;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record EducationRequest(
        @Size(max = 240) String institutionName,
        @Size(max = 120) String degree,
        @Size(max = 160) String fieldOfStudy,
        @Pattern(regexp = "|(?:19|20|21)\\d{2}") String startYear,
        @Pattern(regexp = "|(?:19|20|21)\\d{2}") String graduationYear,
        @Size(max = 80) String grade,
        @Size(max = 200) String location) {
}
