package com.proofr.founderreach.workspace;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public final class EmailDraftSendTypes {
    private EmailDraftSendTypes() {}

    public record SendRequest(boolean createNewAttempt, boolean attachResume) {}

    public record BatchSendRequest(
            @NotEmpty(message = "Select at least one draft.")
            @Size(max = 50, message = "Send no more than 50 drafts at a time.")
            List<@NotNull UUID> draftIds,
            boolean createNewAttempts,
            boolean attachResume) {}

    public record SendResult(UUID draftId, UUID founderId, String founderName, String companyName,
                             String recipientEmail, String status, String message,
                             OffsetDateTime submittedAt, String intendedRecipientEmail) {}

    public record BatchSendResponse(UUID batchId, String status, int total, int processed,
                                    int successful, int failed, int skipped, int unknown,
                                    int notAttempted, List<SendResult> results) {}
}
