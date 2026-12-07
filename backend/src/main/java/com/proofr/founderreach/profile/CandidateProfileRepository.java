package com.proofr.founderreach.profile;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CandidateProfileRepository extends JpaRepository<CandidateProfile, UUID> {
    Optional<CandidateProfile> findFirstByOrderByCreatedAtAsc();
    Optional<CandidateProfile> findFirstByUserIdOrderByCreatedAtDesc(UUID userId);
}
