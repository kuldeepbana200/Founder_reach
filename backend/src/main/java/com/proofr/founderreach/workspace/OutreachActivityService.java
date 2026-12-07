package com.proofr.founderreach.workspace;

import com.proofr.founderreach.auth.CurrentUserService;
import com.proofr.founderreach.profile.ProfileResponse;
import com.proofr.founderreach.profile.ProfileService;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class OutreachActivityService {
    private final JdbcTemplate jdbc;
    private final ProfileService profileService;
    private final CandidateDatabaseService candidateService;
    private final CurrentUserService currentUserService;

    public OutreachActivityService(JdbcTemplate jdbc, ProfileService profileService,
                                   CandidateDatabaseService candidateService,
                                   CurrentUserService currentUserService) {
        this.jdbc = jdbc;
        this.profileService = profileService;
        this.candidateService = candidateService;
        this.currentUserService = currentUserService;
    }

    @Transactional
    public UUID ensureOutreachForCurrentUser(UUID founderId, String initialStatus) {
        currentUserService.requireUser();
        ProfileResponse profile = requireProfile();
        DatabaseCandidate candidate = candidateService.get(founderId);
        if ("REJECTED".equalsIgnoreCase(candidate.recordStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Rejected founders cannot be added to outreach tracking.");
        }
        jdbc.update("""
                INSERT INTO outreach(candidate_profile_id, founder_id, status)
                VALUES (?, ?, ?)
                ON CONFLICT (candidate_profile_id, founder_id) DO NOTHING
                """, profile.id(), founderId, initialStatus);
        return jdbc.queryForObject("""
                SELECT id FROM outreach
                WHERE candidate_profile_id=? AND founder_id=?
                """, UUID.class, profile.id(), founderId);
    }

    @Transactional
    public OutreachActivityView recordForCurrentUser(UUID founderId, OutreachActivityType activityType,
                                                      String details, OffsetDateTime occurredAt,
                                                      String initialStatus) {
        return recordForCurrentUser(founderId, activityType, details, occurredAt, null, initialStatus);
    }

    @Transactional
    public OutreachActivityView recordForCurrentUser(UUID founderId, OutreachActivityType activityType,
                                                      String details, OffsetDateTime occurredAt,
                                                      OffsetDateTime scheduledFor, String initialStatus) {
        return recordForCurrentUser(founderId, activityType, details, occurredAt,
                scheduledFor, null, null, null, initialStatus);
    }

    @Transactional
    public OutreachActivityView recordForCurrentUser(UUID founderId, OutreachActivityType activityType,
                                                      String details, OffsetDateTime occurredAt,
                                                      OffsetDateTime scheduledFor, String nextAction,
                                                      String statusBefore, String statusAfter,
                                                      String initialStatus) {
        UUID outreachId = ensureOutreachForCurrentUser(founderId, initialStatus);
        UUID actorUserId = currentUserService.requireUser().getId();
        OffsetDateTime eventTime = occurredAt == null ? OffsetDateTime.now(ZoneOffset.UTC) : occurredAt;
        if (activityType == OutreachActivityType.DRAFT_PREPARED
                || activityType == OutreachActivityType.DRAFT_EDITED) {
            String previousStatus = jdbc.queryForObject("""
                    SELECT status FROM outreach WHERE id=?
                    """, String.class, outreachId);
            if ("SAVED".equals(previousStatus) || "RESEARCHING".equals(previousStatus)) {
                jdbc.update("""
                        UPDATE outreach SET status='DRAFT_READY', updated_at=now()
                        WHERE id=?
                        """, outreachId);
                insertActivity(outreachId, actorUserId, OutreachActivityType.STATUS_CHANGED,
                        "Status changed from " + previousStatus + " to DRAFT_READY.", eventTime,
                        null, null, previousStatus, "DRAFT_READY");
            }
        }
        return insertActivity(outreachId, actorUserId, activityType, details, eventTime,
                scheduledFor, nextAction, statusBefore, statusAfter);
    }

    private OutreachActivityView insertActivity(UUID outreachId, UUID actorUserId,
                                                 OutreachActivityType activityType, String details,
                                                 OffsetDateTime eventTime, OffsetDateTime scheduledFor,
                                                 String nextAction, String statusBefore, String statusAfter) {
        UUID activityId = jdbc.queryForObject("""
                INSERT INTO outreach_activity(
                    outreach_id, actor_user_id, activity_type, details, occurred_at, scheduled_for,
                    next_action, status_before, status_after)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                RETURNING id
                """, UUID.class,
                outreachId, actorUserId, activityType.name(), details, eventTime, scheduledFor,
                nextAction, statusBefore, statusAfter);
        return findActivity(outreachId, activityId);
    }

    @Transactional(readOnly = true)
    public List<OutreachActivityView> listForCurrentUser(UUID founderId) {
        ProfileResponse profile = requireProfile();
        List<UUID> outreachIds = jdbc.query("""
                SELECT id FROM outreach
                WHERE candidate_profile_id=? AND founder_id=?
                """, (rs, row) -> rs.getObject("id", UUID.class), profile.id(), founderId);
        if (outreachIds.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Outreach tracking record was not found.");
        }
        return jdbc.query("""
                SELECT activity.id, activity.activity_type, activity.details, activity.occurred_at,
                       activity.recorded_at, activity.scheduled_for, activity.next_action,
                       activity.completed_at, activity.cancelled_at,
                       activity.status_before, activity.status_after,
                       actor.full_name actor_name
                FROM outreach_activity activity
                LEFT JOIN app_user actor ON actor.id = activity.actor_user_id
                WHERE activity.outreach_id=?
                ORDER BY activity.occurred_at, activity.recorded_at, activity.id
                """, this::mapActivity, outreachIds.get(0));
    }

    @Transactional
    public void deleteManualActivityForCurrentUser(UUID founderId, UUID activityId) {
        currentUserService.requireUser();
        ProfileResponse profile = requireProfile();
        List<UUID> outreachIds = jdbc.query("""
                SELECT id FROM outreach
                WHERE candidate_profile_id=? AND founder_id=?
                """, (rs, row) -> rs.getObject("id", UUID.class), profile.id(), founderId);
        if (outreachIds.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Outreach activity was not found.");
        }
        UUID outreachId = outreachIds.get(0);
        OutreachActivityView activity = findActivityIfPresent(outreachId, activityId);
        if (activity == null || !isUserManagedActivity(activity.activityType())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                    "This activity was not found or cannot be removed.");
        }
        String currentStatus = jdbc.queryForObject(
                "SELECT status FROM outreach WHERE id=?", String.class, outreachId);
        jdbc.update("""
                DELETE FROM outreach_activity
                WHERE id=? AND outreach_id=?
                  AND activity_type IN (
                      'EMAIL_REVIEWED', 'CONTACTED_MANUALLY', 'RESPONSE_RECEIVED',
                      'FOLLOW_UP_SCHEDULED', 'MEETING_SCHEDULED', 'NOTE_ADDED'
                  )
                """, activityId, outreachId);

        if (activity.statusAfter() != null && activity.statusAfter().equals(currentStatus)) {
            List<String> remainingStatuses = jdbc.query("""
                    SELECT status_after FROM outreach_activity
                    WHERE outreach_id=? AND status_after IS NOT NULL
                    ORDER BY recorded_at DESC, occurred_at DESC, id DESC
                    LIMIT 1
                    """, (rs, row) -> rs.getString("status_after"), outreachId);
            String restoredStatus = remainingStatuses.isEmpty()
                    ? activity.statusBefore() : remainingStatuses.get(0);
            if (restoredStatus != null) {
                jdbc.update("UPDATE outreach SET status=?, updated_at=now() WHERE id=?",
                        restoredStatus, outreachId);
            }
        }
        synchronizeSchedule(outreachId);
    }

    @Transactional
    public OutreachActivityView updateManualActivityForCurrentUser(
            UUID founderId, UUID activityId, OutreachActivityRequest request) {
        UUID outreachId = requireOutreachId(founderId);
        OutreachActivityView existing = findActivityIfPresent(outreachId, activityId);
        if (existing == null || !isEditableActivity(existing.activityType())
                || existing.activityType() != request.activityType()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                    "This activity was not found or cannot be edited.");
        }

        OffsetDateTime occurredAt = request.occurredAt() == null
                ? existing.occurredAt() : request.occurredAt();
        String details = blankOrNull(request.details());
        OffsetDateTime scheduledFor = existing.scheduledFor();
        String nextAction = existing.nextAction();
        if ((existing.activityType() == OutreachActivityType.CONTACTED_MANUALLY
                || existing.activityType() == OutreachActivityType.RESPONSE_RECEIVED)
                && occurredAt.isAfter(OffsetDateTime.now(ZoneOffset.UTC))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Activity date cannot be in the future.");
        }
        if (existing.activityType() == OutreachActivityType.FOLLOW_UP_SCHEDULED) {
            if (request.followUpDate() == null || request.followUpDate().isBefore(
                    java.time.LocalDate.now(ZoneOffset.UTC))) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Choose a follow-up date that is today or later.");
            }
            nextAction = blankOrNull(request.nextAction());
            if (nextAction == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Describe the next action.");
            }
            scheduledFor = request.followUpDate().atStartOfDay().atOffset(ZoneOffset.UTC);
        } else if (existing.activityType() == OutreachActivityType.MEETING_SCHEDULED) {
            if (request.meetingAt() == null || request.meetingAt().isBefore(OffsetDateTime.now(ZoneOffset.UTC))) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Choose a meeting date and time that is in the future.");
            }
            scheduledFor = request.meetingAt();
            nextAction = "Attend scheduled meeting";
        } else if (existing.activityType() == OutreachActivityType.NOTE_ADDED
                || existing.activityType() == OutreachActivityType.RESPONSE_RECEIVED) {
            if (details == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter activity details.");
            }
        }

        jdbc.update("""
                UPDATE outreach_activity
                SET details=?, occurred_at=?, scheduled_for=?, next_action=?,
                    completed_at=CASE WHEN activity_type IN ('FOLLOW_UP_SCHEDULED', 'MEETING_SCHEDULED')
                                      THEN NULL ELSE completed_at END,
                    cancelled_at=CASE WHEN activity_type IN ('FOLLOW_UP_SCHEDULED', 'MEETING_SCHEDULED')
                                      THEN NULL ELSE cancelled_at END
                WHERE id=? AND outreach_id=?
                """, details, occurredAt, scheduledFor, nextAction, activityId, outreachId);
        if (existing.activityType() == OutreachActivityType.MEETING_SCHEDULED) {
            jdbc.update("""
                    UPDATE meeting SET scheduled_at=?, notes=?
                    WHERE activity_id=? AND outreach_id=?
                    """, scheduledFor, details == null ? "" : details, activityId, outreachId);
        }
        synchronizeSchedule(outreachId);
        return findActivity(outreachId, activityId);
    }

    @Transactional
    public OutreachActivityView completeScheduledActivityForCurrentUser(UUID founderId, UUID activityId) {
        UUID outreachId = requireOutreachId(founderId);
        int updated = jdbc.update("""
                UPDATE outreach_activity
                SET completed_at=now()
                WHERE id=? AND outreach_id=?
                  AND activity_type IN ('FOLLOW_UP_SCHEDULED', 'MEETING_SCHEDULED')
                  AND completed_at IS NULL AND cancelled_at IS NULL
                """, activityId, outreachId);
        if (updated != 1) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                    "This pending follow-up or meeting was not found.");
        }
        synchronizeSchedule(outreachId);
        return findActivity(outreachId, activityId);
    }

    @Transactional
    public void clearCurrentScheduleForCurrentUser(UUID founderId) {
        clearCurrentScheduleForCurrentUser(founderId, null);
    }

    @Transactional
    public void clearCurrentScheduleForCurrentUser(UUID founderId, String nextAction) {
        UUID outreachId = requireOutreachId(founderId);
        jdbc.update("""
                UPDATE outreach_activity
                SET cancelled_at=now()
                WHERE outreach_id=? AND activity_type IN ('FOLLOW_UP_SCHEDULED', 'MEETING_SCHEDULED')
                  AND completed_at IS NULL AND cancelled_at IS NULL
                """, outreachId);
        synchronizeSchedule(outreachId, nextAction);
    }

    private void synchronizeSchedule(UUID outreachId) {
        synchronizeSchedule(outreachId, null);
    }

    private void synchronizeSchedule(UUID outreachId, String fallbackNextAction) {
        List<ScheduleState> schedules = jdbc.query("""
                SELECT next_action, scheduled_for
                FROM outreach_activity
                WHERE outreach_id=? AND activity_type IN ('FOLLOW_UP_SCHEDULED', 'MEETING_SCHEDULED')
                  AND completed_at IS NULL AND cancelled_at IS NULL
                ORDER BY recorded_at DESC, occurred_at DESC, id DESC
                LIMIT 1
                """, (rs, row) -> new ScheduleState(rs.getString("next_action"),
                rs.getObject("scheduled_for", OffsetDateTime.class)), outreachId);
        ScheduleState schedule = schedules.isEmpty() ? null : schedules.get(0);
        jdbc.update("""
                UPDATE outreach SET next_action=?, follow_up_at=?, updated_at=now()
                WHERE id=?
                        """, schedule == null ? fallbackNextAction : schedule.nextAction(),
                schedule == null ? null : schedule.scheduledFor(), outreachId);
    }

    private UUID requireOutreachId(UUID founderId) {
        ProfileResponse profile = requireProfile();
        List<UUID> rows = jdbc.query("""
                SELECT id FROM outreach WHERE candidate_profile_id=? AND founder_id=?
                """, (rs, row) -> rs.getObject("id", UUID.class), profile.id(), founderId);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Outreach tracking record was not found.");
        }
        return rows.get(0);
    }

    private OutreachActivityView findActivity(UUID outreachId, UUID activityId) {
        List<OutreachActivityView> rows = jdbc.query("""
                SELECT activity.id, activity.activity_type, activity.details, activity.occurred_at,
                       activity.recorded_at, activity.scheduled_for, activity.next_action,
                       activity.completed_at, activity.cancelled_at,
                       activity.status_before, activity.status_after,
                       actor.full_name actor_name
                FROM outreach_activity activity
                LEFT JOIN app_user actor ON actor.id = activity.actor_user_id
                WHERE activity.outreach_id=? AND activity.id=?
                """, this::mapActivity, outreachId, activityId);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Outreach activity was not found.");
        }
        return rows.get(0);
    }

    private OutreachActivityView findActivityIfPresent(UUID outreachId, UUID activityId) {
        List<OutreachActivityView> rows = jdbc.query("""
                SELECT activity.id, activity.activity_type, activity.details, activity.occurred_at,
                       activity.recorded_at, activity.scheduled_for, activity.next_action,
                       activity.completed_at, activity.cancelled_at,
                       activity.status_before, activity.status_after,
                       actor.full_name actor_name
                FROM outreach_activity activity
                LEFT JOIN app_user actor ON actor.id = activity.actor_user_id
                WHERE activity.outreach_id=? AND activity.id=?
                """, this::mapActivity, outreachId, activityId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private OutreachActivityView mapActivity(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        return new OutreachActivityView(
                rs.getObject("id", UUID.class),
                OutreachActivityType.valueOf(rs.getString("activity_type")),
                rs.getString("details"),
                rs.getObject("occurred_at", OffsetDateTime.class),
                rs.getObject("recorded_at", OffsetDateTime.class),
                rs.getObject("scheduled_for", OffsetDateTime.class),
                rs.getString("next_action"),
                rs.getObject("completed_at", OffsetDateTime.class),
                rs.getObject("cancelled_at", OffsetDateTime.class),
                rs.getString("actor_name"),
                rs.getString("status_before"),
                rs.getString("status_after"));
    }

    private boolean isUserManagedActivity(OutreachActivityType type) {
        return type == OutreachActivityType.EMAIL_REVIEWED
                || isEditableActivity(type);
    }

    private boolean isEditableActivity(OutreachActivityType type) {
        return type == OutreachActivityType.CONTACTED_MANUALLY
                || type == OutreachActivityType.RESPONSE_RECEIVED
                || type == OutreachActivityType.FOLLOW_UP_SCHEDULED
                || type == OutreachActivityType.MEETING_SCHEDULED
                || type == OutreachActivityType.NOTE_ADDED;
    }

    private static String blankOrNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private ProfileResponse requireProfile() {
        ProfileResponse profile = profileService.getProfile();
        if (profile == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Build and save your profile first.");
        }
        return profile;
    }

    private record ScheduleState(String nextAction, OffsetDateTime scheduledFor) {}
}
