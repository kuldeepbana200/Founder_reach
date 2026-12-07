package com.proofr.founderreach.discovery;

import java.util.UUID;

public record SavedCandidateResponse(UUID startupId, UUID founderId, String status) {}
