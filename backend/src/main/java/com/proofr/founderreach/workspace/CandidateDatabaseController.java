package com.proofr.founderreach.workspace;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/candidates")
public class CandidateDatabaseController {
    private final CandidateDatabaseService service;

    public CandidateDatabaseController(CandidateDatabaseService service) { this.service = service; }

    @GetMapping
    public List<DatabaseCandidate> list() { return service.list(); }

    @PostMapping("/manual")
    public DatabaseCandidate addManual(@Valid @RequestBody ManualCandidateRequest request) {
        return service.addManual(request);
    }

    @GetMapping("/{founderId}")
    public DatabaseCandidate get(@PathVariable UUID founderId) { return service.get(founderId); }

    @PutMapping("/{founderId}/saved")
    public ResponseEntity<Void> save(@PathVariable UUID founderId) {
        service.saveSharedFounder(founderId);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{founderId}/saved")
    public ResponseEntity<Void> removeSaved(@PathVariable UUID founderId) {
        service.removeSharedFounderSave(founderId);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/{founderId}/review")
    public DatabaseCandidate review(@PathVariable UUID founderId, @Valid @RequestBody ReviewRequest request) {
        return service.review(founderId, request);
    }
}
