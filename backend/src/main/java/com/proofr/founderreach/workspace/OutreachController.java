package com.proofr.founderreach.workspace;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/outreach")
public class OutreachController {
    private final OutreachService service;
    public OutreachController(OutreachService service) { this.service = service; }

    @GetMapping
    public List<OutreachView> list() { return service.list(); }

    @PostMapping("/{founderId}")
    public OutreachView addToOutreach(@PathVariable UUID founderId) {
        return service.addToOutreach(founderId);
    }

    @GetMapping("/{founderId}/activities")
    public List<OutreachActivityView> activities(@PathVariable UUID founderId) {
        return service.activities(founderId);
    }

    @PutMapping("/{founderId}/activities/{activityId}")
    public OutreachActivityResponse updateActivity(@PathVariable UUID founderId,
                                                    @PathVariable UUID activityId,
                                                    @Valid @RequestBody OutreachActivityRequest request) {
        return service.updateActivity(founderId, activityId, request);
    }

    @PostMapping("/{founderId}/activities/{activityId}/complete")
    public OutreachActivityResponse completeActivity(@PathVariable UUID founderId,
                                                      @PathVariable UUID activityId) {
        return service.completeActivity(founderId, activityId);
    }

    @PostMapping("/{founderId}/activities")
    public OutreachActivityResponse addActivity(@PathVariable UUID founderId,
                                                @Valid @RequestBody OutreachActivityRequest request) {
        return service.addActivity(founderId, request);
    }

    @DeleteMapping("/{founderId}/activities/{activityId}")
    public OutreachView deleteActivity(@PathVariable UUID founderId, @PathVariable UUID activityId) {
        return service.deleteActivity(founderId, activityId);
    }

    @PutMapping("/{founderId}")
    public OutreachView update(@PathVariable UUID founderId, @Valid @RequestBody OutreachUpdateRequest request) {
        return service.update(founderId, request);
    }

    @DeleteMapping("/{founderId}")
    public ResponseEntity<Void> delete(@PathVariable UUID founderId) {
        service.delete(founderId);
        return ResponseEntity.noContent().build();
    }
}
