package com.proofr.founderreach.workspace;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record EmailDraftUpdateRequest(
        @NotBlank(message = "Enter a subject.") @Size(max = 500) String subject,
        @NotBlank(message = "Enter an email body.") @Size(max = 12000) String body) {}
