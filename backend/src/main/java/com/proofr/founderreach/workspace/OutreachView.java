package com.proofr.founderreach.workspace;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

public record OutreachView(UUID founderId, String companyName, String founderName, String companyStatus,
                           String founderRole, String status, String nextAction, LocalDate followUpDate,
                           String notes, OffsetDateTime createdAt, OffsetDateTime updatedAt,
                           OutreachActivityView latestActivity, boolean hasEmailDraft,
                           String lastSendStatus, String lastSendRecipient,
                           OffsetDateTime lastSendStartedAt, OffsetDateTime lastSendCompletedAt) {}
