package com.proofr.founderreach.workspace;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ReviewRequest(
        @NotBlank String status,
        @Size(max = 2000) String officialSourceUrl,
        @NotBlank @Size(max = 2000) String evidenceNote) {}
