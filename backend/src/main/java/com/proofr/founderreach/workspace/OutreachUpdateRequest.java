package com.proofr.founderreach.workspace;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

public record OutreachUpdateRequest(
        @NotBlank(message = "Choose an outreach status.") @Size(max = 32) String status,
        LocalDate followUpDate,
        @Size(max = 1000) String nextAction,
        @Size(max = 4000) String notes) {}
