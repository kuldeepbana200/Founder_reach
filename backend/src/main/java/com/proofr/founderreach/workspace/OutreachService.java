package com.proofr.founderreach.workspace;

import com.proofr.founderreach.auth.CurrentUserService;
import com.proofr.founderreach.profile.ProfileResponse;
import com.proofr.founderreach.profile.ProfileService;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class OutreachService {
    private static final Set<String> ACTIVE_STATUSES = Set.of(
            "SAVED", "DRAFT_READY", "CONTACTED", "REPLIED", "MEETING", "NOT_INTERESTED", "CLOSED");
    private static final Set<String> ACTION_STATUSES = Set.of("CONTACTED", "REPLIED", "MEETING");
    private final JdbcTemplate jdbc;
    private final ProfileService profileService;
    private final CandidateDatabaseService candidateService;
    private final CurrentUserService currentUserService;
    private final OutreachActivityService activityService;

    public OutreachService(JdbcTemplate jdbc, ProfileService profileService,
                           CandidateDatabaseService candidateService, CurrentUserService currentUserService,
                           OutreachActivityService activityService) {
        this.jdbc = jdbc;
        this.profileService = profileService;
        this.candidateService = candidateService;
        this.currentUserService = currentUserService;
        this.activityService = activityService;
    }

    @Transactional(readOnly = true)
    public List<OutreachView> list() {
        ProfileResponse profile = requireProfile();
        return jdbc.query("""
                SELECT f.id founder_id, s.name company_name,
                       CASE WHEN f.identity_status IN ('NEEDS_REVIEW', 'UNRESOLVED', 'NON_PERSON')
                            THEN 'Founder information unavailable' ELSE f.full_name END founder_name,
                       s.record_status company_status, f.role founder_role, o.status,
                       o.next_action, o.follow_up_at, o.notes, o.created_at, o.updated_at,
                       latest.id latest_activity_id, latest.activity_type latest_activity_type,
                       latest.details latest_activity_details, latest.occurred_at latest_activity_occurred_at,
                       latest.recorded_at latest_activity_recorded_at,
                       latest.scheduled_for latest_activity_scheduled_for,
                       latest.next_action latest_activity_next_action,
                       latest.completed_at latest_activity_completed_at,
                       latest.cancelled_at latest_activity_cancelled_at,
                       latest.actor_name latest_activity_actor_name,
                       latest.status_before latest_activity_status_before,
                       latest.status_after latest_activity_status_after,
                       EXISTS (SELECT 1 FROM email_draft d
                               WHERE d.candidate_profile_id=o.candidate_profile_id
                                 AND d.founder_id=o.founder_id) has_email_draft,
                       last_send.status last_send_status,
                       last_send.recipient_email last_send_recipient,
                       last_send.started_at last_send_started_at,
                       last_send.completed_at last_send_completed_at
                FROM outreach o
                JOIN founder f ON f.id = o.founder_id
                JOIN startup s ON s.id = f.startup_id
                LEFT JOIN LATERAL (
                    SELECT activity.id, activity.activity_type, activity.details, activity.occurred_at,
                           activity.recorded_at, activity.scheduled_for, activity.next_action,
                           activity.completed_at, activity.cancelled_at,
                           activity.status_before, activity.status_after,
                           actor.full_name actor_name
                    FROM outreach_activity activity
                    LEFT JOIN app_user actor ON actor.id=activity.actor_user_id
                    WHERE activity.outreach_id = o.id
                    ORDER BY activity.recorded_at DESC, activity.occurred_at DESC, activity.id DESC
                    LIMIT 1
                ) latest ON TRUE
                LEFT JOIN LATERAL (
                    SELECT attempt.status, attempt.recipient_email, attempt.started_at, attempt.completed_at
                    FROM email_draft d
                    JOIN LATERAL (
                        SELECT status, recipient_email, started_at, completed_at
                        FROM email_send_attempt
                        WHERE email_draft_id=d.id
                        ORDER BY started_at DESC, id DESC
                        LIMIT 1
                    ) attempt ON TRUE
                    WHERE d.candidate_profile_id=o.candidate_profile_id
                      AND d.founder_id=o.founder_id
                    ORDER BY d.updated_at DESC, d.id DESC
                    LIMIT 1
                ) last_send ON TRUE
                WHERE o.candidate_profile_id = ?
                  AND (s.owner_user_id = ? OR s.owner_user_id IS NULL)
                  AND f.record_status <> 'REJECTED'
                ORDER BY o.follow_up_at NULLS LAST, s.name, f.full_name
                """, (rs, row) -> {
            OffsetDateTime followUp = rs.getObject("follow_up_at", OffsetDateTime.class);
            UUID latestId = rs.getObject("latest_activity_id", UUID.class);
            OutreachActivityView latest = latestId == null ? null : new OutreachActivityView(
                    latestId,
                    OutreachActivityType.valueOf(rs.getString("latest_activity_type")),
                    rs.getString("latest_activity_details"),
                    rs.getObject("latest_activity_occurred_at", OffsetDateTime.class),
                    rs.getObject("latest_activity_recorded_at", OffsetDateTime.class),
                    rs.getObject("latest_activity_scheduled_for", OffsetDateTime.class),
                    rs.getString("latest_activity_next_action"),
                    rs.getObject("latest_activity_completed_at", OffsetDateTime.class),
                    rs.getObject("latest_activity_cancelled_at", OffsetDateTime.class),
                    rs.getString("latest_activity_actor_name"),
                    rs.getString("latest_activity_status_before"),
                    rs.getString("latest_activity_status_after"));
            return new OutreachView(rs.getObject("founder_id", UUID.class), rs.getString("company_name"),
                    rs.getString("founder_name"), rs.getString("company_status"), rs.getString("founder_role"),
                    rs.getString("status"), rs.getString("next_action"),
                    followUp == null ? null : followUp.toLocalDate(), rs.getString("notes"),
                    rs.getObject("created_at", OffsetDateTime.class),
                    rs.getObject("updated_at", OffsetDateTime.class), latest,
                    rs.getBoolean("has_email_draft"), rs.getString("last_send_status"),
                    rs.getString("last_send_recipient"),
                    rs.getObject("last_send_started_at", OffsetDateTime.class),
                    rs.getObject("last_send_completed_at", OffsetDateTime.class));
        }, profile.id(), currentUserService.requireUser().getId());
    }

    @Transactional
    public OutreachView addToOutreach(UUID founderId) {
        ProfileResponse profile = requireProfile();
        DatabaseCandidate candidate = candidateService.getSavedForCurrentUser(founderId);
        rejectIfNotTrackable(candidate);

        List<UUID> createdOutreach = jdbc.query("""
                INSERT INTO outreach(candidate_profile_id, founder_id, status)
                VALUES (?, ?, 'SAVED')
                ON CONFLICT (candidate_profile_id, founder_id) DO NOTHING
                RETURNING id
                """, (rs, row) -> rs.getObject("id", UUID.class), profile.id(), founderId);
        if (!createdOutreach.isEmpty()) {
            activityService.recordForCurrentUser(founderId, OutreachActivityType.OUTREACH_TRACKING_STARTED,
                    "Outreach tracking started.", OffsetDateTime.now(ZoneOffset.UTC), "SAVED");
        }
        return findInList(founderId);
    }

    @Transactional
    public OutreachView update(UUID founderId, OutreachUpdateRequest request) {
        ProfileResponse profile = requireProfile();
        OutreachState previous = findState(profile.id(), founderId);
        DatabaseCandidate candidate = previous == null
                ? candidateService.getDiscoverable(founderId)
                : candidateService.get(founderId);
        rejectIfNotTrackable(candidate);

        String status = request.status().trim().toUpperCase();
        boolean unchangedLegacyStatus = previous != null
                && "RESEARCHING".equals(previous.status()) && "RESEARCHING".equals(status);
        if (!ACTIVE_STATUSES.contains(status) && !unchangedLegacyStatus) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a valid outreach status.");
        }
        if (ACTION_STATUSES.contains(status)
                && (previous == null || !previous.status().equals(status))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Log contact, response, or meeting actions using the activity controls.");
        }
        if ("DRAFT_READY".equals(status)) {
            requireDraftExists(profile.id(), founderId);
        }

        boolean terminalStatus = "NOT_INTERESTED".equals(status) || "CLOSED".equals(status);
        LocalDate followUpDate = terminalStatus ? null : request.followUpDate();
        if (followUpDate != null && followUpDate.isBefore(LocalDate.now(ZoneOffset.UTC))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Follow-up date must be today or later.");
        }
        String nextAction = terminalStatus ? null : request.nextAction() == null
                ? previous == null ? null : previous.nextAction()
                : blankOrNull(request.nextAction());
        OffsetDateTime followUpAt = followUpDate == null ? null
                : followUpDate.atStartOfDay().atOffset(ZoneOffset.UTC);
        String notes = request.notes() == null ? "" : request.notes().trim();
        boolean followUpChanged = previous == null
                || !java.util.Objects.equals(previous.followUpDate(), followUpDate)
                || !java.util.Objects.equals(previous.nextAction(), nextAction);
        boolean previouslyTerminal = previous != null
                && ("NOT_INTERESTED".equals(previous.status()) || "CLOSED".equals(previous.status()));
        if (previous != null && ((followUpChanged && followUpDate != null)
                || (terminalStatus && !previouslyTerminal))) {
            activityService.clearCurrentScheduleForCurrentUser(founderId);
        }

        jdbc.update("""
                INSERT INTO outreach(candidate_profile_id, founder_id, status, next_action, follow_up_at, notes)
                VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT (candidate_profile_id, founder_id) DO UPDATE SET
                  status = EXCLUDED.status,
                  next_action = EXCLUDED.next_action,
                  follow_up_at = EXCLUDED.follow_up_at,
                  notes = EXCLUDED.notes,
                  updated_at = now()
                """, profile.id(), founderId, status, nextAction, followUpAt, notes);

        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        if (previous != null && !previous.status().equals(status)) {
            activityService.recordForCurrentUser(founderId, OutreachActivityType.STATUS_CHANGED,
                    "Status changed from " + previous.status() + " to " + status + ".", now,
                    null, null, previous.status(), status, "SAVED");
        }
        if (followUpDate != null && followUpChanged) {
            activityService.recordForCurrentUser(founderId, OutreachActivityType.FOLLOW_UP_SCHEDULED,
                    scheduleDetails(nextAction, followUpDate), now,
                    followUpDate.atStartOfDay().atOffset(ZoneOffset.UTC), nextAction,
                    null, null, "SAVED");
        } else if (previous != null && followUpChanged && followUpDate == null) {
            activityService.clearCurrentScheduleForCurrentUser(founderId, nextAction);
        }
        if ((previous == null || !java.util.Objects.equals(previous.notes(), notes)) && !notes.isBlank()) {
            activityService.recordForCurrentUser(founderId, OutreachActivityType.NOTE_ADDED,
                    notes, now, "SAVED");
        }
        return findInList(founderId);
    }

    @Transactional
    public OutreachActivityResponse addActivity(UUID founderId, OutreachActivityRequest request) {
        OutreachActivityType type = request.activityType();
        if (type == OutreachActivityType.DRAFT_PREPARED
                || type == OutreachActivityType.DRAFT_EDITED
                || type == OutreachActivityType.TEST_EMAIL_SENT_TO_SELF
                || type == OutreachActivityType.FOUNDER_EMAIL_SENT
                || type == OutreachActivityType.TEST_REDIRECTED_DELIVERY
                || type == OutreachActivityType.OUTREACH_TRACKING_STARTED
                || type == OutreachActivityType.LEGACY_STATE_SNAPSHOT) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "This activity is recorded by the application and cannot be submitted manually.");
        }
        UUID outreachId = activityService.ensureOutreachForCurrentUser(founderId, "SAVED");
        ProfileResponse profile = requireProfile();
        OutreachState previous = findStateById(profile.id(), founderId);
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        OffsetDateTime occurredAt = request.occurredAt() == null ? now : request.occurredAt();
        String details = blankOrNull(request.details());
        String statusBefore = previous == null ? "SAVED" : previous.status();
        String statusAfter = null;
        String activityNextAction = null;

        if (type == OutreachActivityType.CONTACTED_MANUALLY) {
            if (!Boolean.TRUE.equals(request.confirmed())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Confirm that you contacted the founder outside FounderReach.");
            }
            rejectFuture(occurredAt, "Contact date cannot be in the future.");
            jdbc.update("""
                    UPDATE outreach SET status='CONTACTED', last_action_at=?, updated_at=now()
                    WHERE id=?
                    """, occurredAt, outreachId);
            if (!"CONTACTED".equals(statusBefore)) statusAfter = "CONTACTED";
        }
        if (type == OutreachActivityType.RESPONSE_RECEIVED) {
            requireText(details, "Add a short summary of the response.");
            rejectFuture(occurredAt, "Response date cannot be in the future.");
            jdbc.update("""
                    UPDATE outreach SET status='REPLIED', last_action_at=?,
                        next_action=NULL, follow_up_at=NULL, updated_at=now()
                    WHERE id=?
                    """, occurredAt, outreachId);
            activityService.clearCurrentScheduleForCurrentUser(founderId);
            statusAfter = "REPLIED";
        }
        if (type == OutreachActivityType.MEETING_SCHEDULED) {
            if (request.meetingAt() == null || request.meetingAt().isBefore(now)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Choose a meeting date and time in the future.");
            }
            String meetingAction = "Attend scheduled meeting";
            LocalDate meetingDate = request.meetingAt().toLocalDate();
            activityService.clearCurrentScheduleForCurrentUser(founderId);
            jdbc.update("""
                    UPDATE outreach SET status='MEETING', last_action_at=?,
                        next_action=?, follow_up_at=?, updated_at=now()
                    WHERE id=?
                    """, now, meetingAction,
                    meetingDate.atStartOfDay().atOffset(ZoneOffset.UTC), outreachId);
            activityNextAction = meetingAction;
            statusAfter = "MEETING";
        }
        if (type == OutreachActivityType.FOLLOW_UP_SCHEDULED) {
            String nextAction = blankOrNull(request.nextAction());
            if (nextAction == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Describe the next action.");
            }
            LocalDate followUpDate = request.followUpDate();
            validateFollowUpDate(followUpDate);
            activityService.clearCurrentScheduleForCurrentUser(founderId);
            jdbc.update("""
                    UPDATE outreach SET next_action=?, follow_up_at=?, updated_at=now()
                    WHERE id=?
                    """, nextAction, followUpDate.atStartOfDay().atOffset(ZoneOffset.UTC), outreachId);
            activityNextAction = nextAction;
            details = scheduleDetails(nextAction, followUpDate);
            if (blankOrNull(request.details()) != null) details += " - " + request.details().trim();
        }
        if (type == OutreachActivityType.NOTE_ADDED) {
            requireText(details, "Enter a note to add.");
        }
        if (type == OutreachActivityType.STATUS_CHANGED) {
            String previousStatus = previous == null ? "SAVED" : previous.status();
            String newStatus = request.newStatus() == null ? "" : request.newStatus().trim().toUpperCase();
            if (!ACTIVE_STATUSES.contains(newStatus) || ACTION_STATUSES.contains(newStatus)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Choose a status that does not represent an unrecorded contact, response, or meeting.");
            }
            if ("DRAFT_READY".equals(newStatus)) {
                requireDraftExists(profile.id(), founderId);
            }
            if (previousStatus.equals(newStatus)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The outreach is already in that status.");
            }
            jdbc.update("""
                    UPDATE outreach SET status=?, next_action=CASE WHEN ? IN ('NOT_INTERESTED', 'CLOSED')
                        THEN NULL ELSE next_action END,
                        follow_up_at=CASE WHEN ? IN ('NOT_INTERESTED', 'CLOSED')
                        THEN NULL ELSE follow_up_at END,
                        updated_at=now()
                    WHERE id=?
                    """, newStatus, newStatus, newStatus, outreachId);
            if ("NOT_INTERESTED".equals(newStatus) || "CLOSED".equals(newStatus)) {
                activityService.clearCurrentScheduleForCurrentUser(founderId);
            }
            statusAfter = newStatus;
            details = details == null
                    ? "Status changed from " + previousStatus + " to " + newStatus + "."
                    : details;
        }
        if (type == OutreachActivityType.EMAIL_REVIEWED) {
            Boolean hasDraft = jdbc.queryForObject("""
                    SELECT EXISTS (
                        SELECT 1 FROM email_draft
                        WHERE candidate_profile_id=? AND founder_id=?
                    )
                    """, Boolean.class, profile.id(), founderId);
            if (!Boolean.TRUE.equals(hasDraft)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Generate a draft before marking it reviewed.");
            }
            details = "Draft explicitly marked as reviewed.";
        }

        OffsetDateTime eventTime = type == OutreachActivityType.CONTACTED_MANUALLY
                || type == OutreachActivityType.RESPONSE_RECEIVED ? occurredAt : now;
        OffsetDateTime scheduledFor = type == OutreachActivityType.MEETING_SCHEDULED
                ? request.meetingAt() : null;
        OutreachActivityView activity = activityService.recordForCurrentUser(
                founderId, type, details, eventTime, scheduledFor, activityNextAction,
                statusAfter == null ? null : statusBefore, statusAfter, "SAVED");
        if (type == OutreachActivityType.MEETING_SCHEDULED) {
            jdbc.update("""
                    INSERT INTO meeting(outreach_id, scheduled_at, notes, activity_id)
                    VALUES (?, ?, ?, ?)
                    """, outreachId, request.meetingAt(), details == null ? "" : details, activity.id());
        }
        return new OutreachActivityResponse(findInList(founderId), activity);
    }

    @Transactional(readOnly = true)
    public List<OutreachActivityView> activities(UUID founderId) {
        return activityService.listForCurrentUser(founderId);
    }

    @Transactional
    public OutreachView deleteActivity(UUID founderId, UUID activityId) {
        activityService.deleteManualActivityForCurrentUser(founderId, activityId);
        return findInList(founderId);
    }

    @Transactional
    public OutreachActivityResponse updateActivity(UUID founderId, UUID activityId,
                                                    OutreachActivityRequest request) {
        OutreachActivityView activity = activityService.updateManualActivityForCurrentUser(
                founderId, activityId, request);
        return new OutreachActivityResponse(findInList(founderId), activity);
    }

    @Transactional
    public OutreachActivityResponse completeActivity(UUID founderId, UUID activityId) {
        OutreachActivityView activity = activityService.completeScheduledActivityForCurrentUser(
                founderId, activityId);
        return new OutreachActivityResponse(findInList(founderId), activity);
    }

    @Transactional
    public void delete(UUID founderId) {
        ProfileResponse profile = requireProfile();
        int deleted = jdbc.update("""
                DELETE FROM outreach
                WHERE candidate_profile_id = ? AND founder_id = ?
                """, profile.id(), founderId);
        if (deleted == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Outreach tracking record was not found.");
        }
    }

    private OutreachView findInList(UUID founderId) {
        return list().stream().filter(item -> item.founderId().equals(founderId)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Outreach tracking record was not found."));
    }

    private OutreachState findState(UUID profileId, UUID founderId) {
        List<OutreachState> rows = jdbc.query("""
                SELECT status, next_action, follow_up_at, notes
                FROM outreach WHERE candidate_profile_id=? AND founder_id=?
                """, (rs, row) -> {
            OffsetDateTime followUp = rs.getObject("follow_up_at", OffsetDateTime.class);
            return new OutreachState(rs.getString("status"), rs.getString("next_action"),
                    followUp == null ? null : followUp.toLocalDate(), rs.getString("notes"));
        }, profileId, founderId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private OutreachState findStateById(UUID profileId, UUID founderId) {
        OutreachState state = findState(profileId, founderId);
        if (state == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Outreach tracking record was not found.");
        }
        return state;
    }

    private void validateFollowUpDate(LocalDate date) {
        if (date == null || date.isBefore(LocalDate.now(ZoneOffset.UTC))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Follow-up date must be today or later.");
        }
    }

    private void rejectFuture(OffsetDateTime date, String message) {
        if (date.isAfter(OffsetDateTime.now(ZoneOffset.UTC))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
        }
    }

    private void requireText(String value, String message) {
        if (value == null || value.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
        }
    }

    private void requireDraftExists(UUID profileId, UUID founderId) {
        Boolean hasDraft = jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM email_draft
                    WHERE candidate_profile_id=? AND founder_id=?
                )
                """, Boolean.class, profileId, founderId);
        if (!Boolean.TRUE.equals(hasDraft)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Generate a draft before marking outreach as draft ready.");
        }
    }

    private void rejectIfNotTrackable(DatabaseCandidate candidate) {
        if ("REJECTED".equalsIgnoreCase(candidate.recordStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Rejected founders cannot be added to outreach tracking.");
        }
    }

    private static String scheduleDetails(String nextAction, LocalDate date) {
        return "Next action: " + (nextAction == null ? "Not specified" : nextAction)
                + "; follow-up date: " + date + ".";
    }

    private static String blankOrNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private ProfileResponse requireProfile() {
        ProfileResponse profile = profileService.getProfile();
        if (profile == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Build and save your profile first.");
        return profile;
    }

    private record OutreachState(String status, String nextAction, LocalDate followUpDate, String notes) {}
}
