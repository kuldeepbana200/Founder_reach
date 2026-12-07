package com.proofr.founderreach.workspace;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.proofr.founderreach.auth.AppUser;
import com.proofr.founderreach.auth.CurrentUserService;
import com.proofr.founderreach.profile.ProfileResponse;
import com.proofr.founderreach.profile.ProfileService;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.transaction.PlatformTransactionManager;

class EmailDraftServiceTest {
    @Test
    void softDeletesDraftWithoutDeletingItsEmailHistory() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        ProfileService profileService = mock(ProfileService.class);
        CurrentUserService currentUserService = mock(CurrentUserService.class);
        AppUser user = mock(AppUser.class);
        UUID draftId = UUID.randomUUID();
        UUID profileId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        when(profileService.getProfile()).thenReturn(new ProfileResponse(profileId,
                null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null));
        when(currentUserService.requireUser()).thenReturn(user);
        when(user.getId()).thenReturn(userId);
        doReturn(1).when(jdbc).update(anyString(),
                eq(draftId), eq(profileId), eq(userId), eq(userId));

        EmailDraftService service = new EmailDraftService(jdbc, new ObjectMapper(), profileService,
                mock(CandidateDatabaseService.class), mock(CandidateFounderMatchingEngine.class),
                mock(Environment.class), mock(JavaMailSender.class), currentUserService,
                mock(OutreachActivityService.class), mock(TestEmailConfigurationService.class),
                mock(PlatformTransactionManager.class));

        service.delete(draftId);

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).update(sql.capture(), eq(draftId), eq(profileId), eq(userId), eq(userId));
        assertTrue(sql.getValue().contains("SET deleted_at = now()"));
        assertFalse(sql.getValue().contains("DELETE FROM"));
        assertFalse(sql.getValue().contains("email_send_attempt"));
    }
}
