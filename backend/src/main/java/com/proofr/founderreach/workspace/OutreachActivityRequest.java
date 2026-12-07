package com.proofr.founderreach.workspace;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.OffsetDateTime;

public record OutreachActivityRequest(
        @NotNull(message = "Choose an activity type.") OutreachActivityType activityType,
        Boolean confirmed,
        @Size(max = 4000) String details,
        OffsetDateTime occurredAt,
        @Size(max = 1000) String nextAction,
        LocalDate followUpDate,
        OffsetDateTime meetingAt,
        @Size(max = 32) String newStatus) {}
