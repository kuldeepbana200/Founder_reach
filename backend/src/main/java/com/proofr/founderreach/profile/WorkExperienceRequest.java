package com.proofr.founderreach.profile;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record WorkExperienceRequest(
        @NotBlank @Size(max = 200) String companyName,
        @NotBlank @Size(max = 160) String roleTitle,
        @NotBlank @Size(max = 2000) String description,
        @Size(max = 1000) String technologies,
        @NotBlank @Pattern(regexp = "\\d{4}-(0[1-9]|1[0-2])", message = "Use a valid start month") String startDate,
        @Pattern(regexp = "|\\d{4}-(0[1-9]|1[0-2])", message = "Use a valid end month") String endDate,
        boolean currentRole) {
}
