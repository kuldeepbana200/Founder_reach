package com.proofr.founderreach.workspace;

import java.time.OffsetDateTime;
import java.util.UUID;

public record OutreachActivityView(UUID id, OutreachActivityType activityType, String details,
                                   OffsetDateTime occurredAt, OffsetDateTime recordedAt,
                                   OffsetDateTime scheduledFor, String nextAction,
                                   OffsetDateTime completedAt, OffsetDateTime cancelledAt,
                                   String actorName,
                                   String statusBefore, String statusAfter) {}
