package com.proofr.founderreach.workspace;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public record EmailDraftResponse(UUID id, UUID founderId, String companyName, String founderName,
                                 String subject, String body, List<String> factualBasis,
                                 String founderEmail, String founderEmailSourceUrl, String founderEmailStatus,
                                 boolean sendable, String sendabilityMessage,
                                 UUID legacyCampaignDraftId, String legacyCampaignName,
                                 String legacyCampaignStatus, OffsetDateTime reviewedAt,
                                 boolean sendRequiresConfirmation,
                                 String lastSendStatus, String lastSendRecipient,
                                 OffsetDateTime lastSendStartedAt, OffsetDateTime lastSendCompletedAt,
                                 OffsetDateTime updatedAt, String testRecipient,
                                 OffsetDateTime testSubmittedAt, String testSendStatus,
                                 String personalizationSummary,
                                 List<String> missingInformationWarnings,
                                 List<EmailDraftService.PersonalizationEvidence> personalizationEvidence,
                                 boolean limitedPersonalization) {}
