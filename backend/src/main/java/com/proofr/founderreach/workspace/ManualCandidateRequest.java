package com.proofr.founderreach.workspace;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Email;

public record ManualCandidateRequest(
        @NotBlank @Size(max = 240) String companyName,
        @Size(max = 2000) String websiteUrl,
        @Size(max = 160) String industry,
        @Size(max = 160) String location,
        @Size(max = 4000) String companyDescription,
        @NotBlank @Size(max = 200) String founderName,
        @Size(max = 160) String founderRole,
        @Size(max = 4000) String founderDescription,
        @Size(max = 2000) String founderProfileUrl,
        @Email @Size(max = 320) String founderEmail,
        @Size(max = 2000) String emailSource,
        @NotBlank @Size(max = 2000) String sourceUrl,
        @NotBlank @Size(max = 2000) String evidenceNote) {}
