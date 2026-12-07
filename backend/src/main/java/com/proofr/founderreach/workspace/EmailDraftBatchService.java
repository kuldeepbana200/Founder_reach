package com.proofr.founderreach.workspace;

import com.proofr.founderreach.api.ApiException;
import com.proofr.founderreach.auth.CurrentUserService;
import com.proofr.founderreach.workspace.EmailDraftSendTypes.BatchSendRequest;
import com.proofr.founderreach.workspace.EmailDraftSendTypes.BatchSendResponse;
import com.proofr.founderreach.workspace.EmailDraftSendTypes.SendResult;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.concurrent.DelegatingSecurityContextRunnable;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class EmailDraftBatchService {
    private final CurrentUserService currentUserService;
    private final EmailDraftService emailDraftService;
    private final TestEmailConfigurationService testEmailConfigurationService;
    private final int delayMs;
    private final ConcurrentMap<UUID, BatchJob> jobs = new ConcurrentHashMap<>();
    private final ConcurrentMap<UUID, UUID> activeBatchByUser = new ConcurrentHashMap<>();

    public EmailDraftBatchService(CurrentUserService currentUserService,
                                  EmailDraftService emailDraftService,
                                  TestEmailConfigurationService testEmailConfigurationService,
                                  @Value("${app.email.batch-delay-ms:1000}") int delayMs) {
        if (delayMs < 0 || delayMs > 30000) {
            throw new IllegalArgumentException("Email batch delay must be between 0 and 30000 milliseconds.");
        }
        this.currentUserService = currentUserService;
        this.emailDraftService = emailDraftService;
        this.testEmailConfigurationService = testEmailConfigurationService;
        this.delayMs = delayMs;
    }

    public BatchSendResponse start(BatchSendRequest request) {
        UUID userId = currentUserService.requireUser().getId();
        List<UUID> requestedIds = request.draftIds();
        if (requestedIds == null || requestedIds.isEmpty() || requestedIds.size() > 50
                || requestedIds.stream().anyMatch(java.util.Objects::isNull)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Choose between 1 and 50 valid drafts.");
        }
        if (requestedIds.stream().distinct().count() != requestedIds.size()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "A draft cannot be included more than once in a batch.");
        }

        testEmailConfigurationService.requireOutreachTestRecipient();
        List<EmailDraftResponse> drafts = emailDraftService.getOwnedDrafts(requestedIds);
        UUID batchId = UUID.randomUUID();
        BatchJob job = new BatchJob(batchId, userId, request.createNewAttempts(),
                request.attachResume(), drafts);
        if (activeBatchByUser.putIfAbsent(userId, batchId) != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "An email batch is already running for this account.");
        }
        jobs.put(batchId, job);
        removeExpiredJobs();
        try {
            CompletableFuture.runAsync(new DelegatingSecurityContextRunnable(() -> sendBatch(job)));
        } catch (RuntimeException exception) {
            jobs.remove(batchId);
            activeBatchByUser.remove(userId, batchId);
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "The email batch could not be started.");
        }
        return job.snapshot();
    }

    public BatchSendResponse get(UUID batchId) {
        UUID userId = currentUserService.requireUser().getId();
        BatchJob job = jobs.get(batchId);
        if (job == null || !job.ownerUserId.equals(userId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Email batch was not found.");
        }
        return job.snapshot();
    }

    private void sendBatch(BatchJob job) {
        try {
            List<EmailDraftResponse> eligible = preflight(job);
            for (int index = 0; index < eligible.size(); index++) {
                if (Thread.currentThread().isInterrupted()) break;
                EmailDraftResponse draft = eligible.get(index);
                job.update(draft, "SENDING", null, "Submitting redirected test delivery.", null);
                try {
                    SendResult result = emailDraftService.sendFounderEmail(
                            draft.id(), job.createNewAttempts, job.attachResume);
                    job.setResult(result);
                } catch (ApiException exception) {
                    job.update(draft, "FAILED", null, exception.getMessage(),
                            OffsetDateTime.now(ZoneOffset.UTC));
                } catch (ResponseStatusException exception) {
                    String status = exception.getStatusCode() == HttpStatus.CONFLICT
                            ? "SKIPPED" : "FAILED";
                    job.update(draft, status, null, safeReason(exception),
                            OffsetDateTime.now(ZoneOffset.UTC));
                } catch (RuntimeException exception) {
                    job.update(draft, "FAILED", null,
                            "The email could not be submitted. No automatic retry was made.",
                            OffsetDateTime.now(ZoneOffset.UTC));
                }
                if (!waitBeforeNext(index, eligible.size())) break;
            }
        } finally {
            job.complete();
            activeBatchByUser.remove(job.ownerUserId, job.id);
        }
    }

    private List<EmailDraftResponse> preflight(BatchJob job) {
        List<EmailDraftResponse> eligible = new ArrayList<>();
        Set<UUID> includedFounders = new HashSet<>();
        for (EmailDraftResponse draft : job.drafts) {
            String reason = null;
            if (draft.subject() == null || draft.subject().isBlank()
                    || draft.body() == null || draft.body().isBlank()) {
                reason = "Add a subject and email body before sending.";
            } else if (!includedFounders.add(draft.founderId())) {
                reason = "Only one draft per founder can be sent in a batch.";
            }
            if (reason == null) {
                eligible.add(draft);
            } else {
                job.update(draft, "SKIPPED", null, reason, null);
            }
        }
        return eligible;
    }

    private boolean waitBeforeNext(int index, int total) {
        if (index + 1 >= total || delayMs == 0) return true;
        try {
            Thread.sleep(delayMs);
            return true;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private void removeExpiredJobs() {
        OffsetDateTime expiry = OffsetDateTime.now(ZoneOffset.UTC).minusHours(1);
        jobs.entrySet().removeIf(entry -> entry.getValue().isExpired(expiry));
    }

    private static String safeReason(ResponseStatusException exception) {
        String reason = exception.getReason();
        return reason == null || reason.isBlank()
                ? "The email could not be submitted."
                : reason;
    }

    private static final class BatchJob {
        private final UUID id;
        private final UUID ownerUserId;
        private final boolean createNewAttempts;
        private final boolean attachResume;
        private final List<EmailDraftResponse> drafts;
        private final List<SendResult> results;
        private volatile boolean completed;
        private volatile OffsetDateTime completedAt;

        private BatchJob(UUID id, UUID ownerUserId, boolean createNewAttempts,
                         boolean attachResume, List<EmailDraftResponse> drafts) {
            this.id = id;
            this.ownerUserId = ownerUserId;
            this.createNewAttempts = createNewAttempts;
            this.attachResume = attachResume;
            this.drafts = List.copyOf(drafts);
            this.results = new ArrayList<>(drafts.stream().map(draft ->
                    new SendResult(draft.id(), draft.founderId(), draft.founderName(),
                            draft.companyName(), draft.founderEmail(), "NOT_ATTEMPTED",
                            "Waiting to send test/redirected delivery.", null,
                            draft.founderEmail())).toList());
        }

        private synchronized void update(EmailDraftResponse draft, String status, String recipient,
                                         String message, OffsetDateTime submittedAt) {
            int index = indexOf(draft.id());
            results.set(index, new SendResult(draft.id(), draft.founderId(), draft.founderName(),
                    draft.companyName(), recipient, status, message, submittedAt,
                    draft.founderEmail()));
        }

        private synchronized void setResult(SendResult result) {
            results.set(indexOf(result.draftId()), result);
        }

        private int indexOf(UUID draftId) {
            for (int index = 0; index < drafts.size(); index++) {
                if (drafts.get(index).id().equals(draftId)) return index;
            }
            throw new IllegalArgumentException("Draft is not part of this batch.");
        }

        private void complete() {
            completedAt = OffsetDateTime.now(ZoneOffset.UTC);
            completed = true;
        }

        private boolean isExpired(OffsetDateTime expiry) {
            return completed && completedAt != null && completedAt.isBefore(expiry);
        }

        private synchronized BatchSendResponse snapshot() {
            List<SendResult> snapshot = List.copyOf(results);
            int successful = (int) snapshot.stream().filter(result ->
                    "SMTP_ACCEPTED".equals(result.status())).count();
            int failed = (int) snapshot.stream().filter(result ->
                    "FAILED".equals(result.status())).count();
            int skipped = (int) snapshot.stream().filter(result ->
                    "SKIPPED".equals(result.status())).count();
            int unknown = (int) snapshot.stream().filter(result ->
                    "UNKNOWN".equals(result.status())).count();
            int notAttempted = (int) snapshot.stream().filter(result ->
                    "NOT_ATTEMPTED".equals(result.status())).count();
            int sending = (int) snapshot.stream().filter(result ->
                    "SENDING".equals(result.status())).count();
            int processed = snapshot.size() - notAttempted - sending;
            return new BatchSendResponse(id, completed ? "COMPLETED" : "RUNNING",
                    snapshot.size(), processed, successful, failed, skipped, unknown,
                    notAttempted, snapshot);
        }
    }
}
