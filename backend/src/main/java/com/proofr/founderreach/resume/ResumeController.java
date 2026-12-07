package com.proofr.founderreach.resume;

import java.util.UUID;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/resumes")
public class ResumeController {
    private final ResumeService service;

    public ResumeController(ResumeService service) {
        this.service = service;
    }

    @GetMapping("/current")
    public ResponseEntity<ResumeTypes.ResumeResponse> current() {
        ResumeTypes.ResumeResponse resume = service.latest();
        return resume == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(resume);
    }

    @GetMapping("/attachment-availability")
    public ResumeTypes.AttachmentAvailability attachmentAvailability() {
        return service.latestAttachmentAvailability();
    }

    @PostMapping("/upload")
    public ResumeTypes.ResumeResponse upload(@RequestParam("file") MultipartFile file) {
        return service.upload(file);
    }

    @PostMapping("/{resumeId}/parse")
    public ResumeTypes.ResumeResponse parse(@PathVariable UUID resumeId) {
        return service.parse(resumeId);
    }

    @PostMapping("/{resumeId}/approve")
    public ResumeTypes.ResumeResponse approve(@PathVariable UUID resumeId,
                                               @Valid @RequestBody ResumeApprovalRequest request) {
        return service.approve(resumeId, request);
    }

    @DeleteMapping("/{resumeId}")
    public ResponseEntity<Void> remove(@PathVariable UUID resumeId) {
        service.remove(resumeId);
        return ResponseEntity.noContent().build();
    }
}
