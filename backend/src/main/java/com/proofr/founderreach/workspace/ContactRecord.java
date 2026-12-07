package com.proofr.founderreach.workspace;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

public record ContactRecord(
        UUID id,
        String email,
        String ownerType,
        String contactType,
        String discoverySource,
        String sourceUrl,
        String sourceTitle,
        OffsetDateTime discoveredAt,
        String verificationStatus,
        OffsetDateTime lastVerifiedAt,
        String verificationMethod,
        String evidence,
        BigDecimal confidence) {}
