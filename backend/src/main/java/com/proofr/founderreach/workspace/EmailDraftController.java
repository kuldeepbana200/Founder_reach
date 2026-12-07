package com.proofr.founderreach.workspace;

import com.proofr.founderreach.workspace.EmailDraftSendTypes.BatchSendRequest;
import com.proofr.founderreach.workspace.EmailDraftSendTypes.BatchSendResponse;
import com.proofr.founderreach.workspace.EmailDraftSendTypes.SendRequest;
import com.proofr.founderreach.workspace.EmailDraftSendTypes.SendResult;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/drafts")
public class EmailDraftController {
    private final EmailDraftService service;
    private final EmailDraftBatchService batchService;
    private final TestEmailConfigurationService testEmailConfigurationService;

    public EmailDraftController(EmailDraftService service, EmailDraftBatchService batchService,
                                TestEmailConfigurationService testEmailConfigurationService) {
        this.service = service;
        this.batchService = batchService;
        this.testEmailConfigurationService = testEmailConfigurationService;
    }

    @GetMapping
    public List<EmailDraftResponse> list() {
        return service.list();
    }

    @GetMapping("/send-configuration")
    public TestEmailConfigurationService.TestInboxStatus sendConfiguration() {
        return testEmailConfigurationService.outreachTestInboxStatus();
    }

    @GetMapping("/{draftId}")
    public EmailDraftResponse get(@PathVariable UUID draftId) {
        return service.get(draftId);
    }

    @GetMapping("/by-founder/{founderId}")
    public ResponseEntity<EmailDraftResponse> getLatestForFounder(@PathVariable UUID founderId) {
        try {
            return ResponseEntity.ok(service.getLatestForFounder(founderId));
        } catch (org.springframework.web.server.ResponseStatusException exception) {
            if (exception.getStatusCode() == HttpStatus.NOT_FOUND) {
                return ResponseEntity.noContent().build();
            }
            throw exception;
        }
    }

    @PostMapping("/founder/{founderId}/generate")
    public EmailDraftResponse generate(@PathVariable UUID founderId) {
        return service.generate(founderId);
    }

    @PutMapping("/{draftId}")
    public EmailDraftResponse update(@PathVariable UUID draftId,
                                     @Valid @RequestBody EmailDraftUpdateRequest request) {
        return service.update(draftId, request);
    }

    @PostMapping("/{draftId}/regenerate")
    public EmailDraftResponse regenerate(@PathVariable UUID draftId) {
        return service.regenerate(draftId);
    }

    @PostMapping("/{draftId}/approve")
    public EmailDraftResponse approve(@PathVariable UUID draftId) {
        return service.approve(draftId);
    }

    @PostMapping("/{draftId}/send")
    public SendResult send(@PathVariable UUID draftId,
                           @RequestBody(required = false) SendRequest request) {
        return service.sendFounderEmail(draftId,
                request != null && request.createNewAttempt(),
                request != null && request.attachResume());
    }

    @PostMapping("/send-batch")
    public ResponseEntity<BatchSendResponse> startBatch(@Valid @RequestBody BatchSendRequest request) {
        return ResponseEntity.accepted().body(batchService.start(request));
    }

    @GetMapping("/send-batch/{batchId}")
    public BatchSendResponse getBatch(@PathVariable UUID batchId) {
        return batchService.get(batchId);
    }

    @DeleteMapping("/{draftId}")
    public ResponseEntity<Void> delete(@PathVariable UUID draftId) {
        service.delete(draftId);
        return ResponseEntity.noContent().build();
    }
}
