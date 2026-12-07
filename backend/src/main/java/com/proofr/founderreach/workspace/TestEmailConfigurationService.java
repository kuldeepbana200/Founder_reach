package com.proofr.founderreach.workspace;

import com.proofr.founderreach.api.ApiException;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class TestEmailConfigurationService {
    private final Environment environment;

    public TestEmailConfigurationService(Environment environment) {
        this.environment = environment;
    }

    public void requireConfigured() {
        requireConfigured(
                "TEST_EMAIL_CONFIGURATION_MISSING",
                "Test email service is not configured. Please contact the application administrator.");
    }

    public void requireFounderSendConfigured() {
        requireConfigured(
                "EMAIL_CONFIGURATION_MISSING",
                "Email service is not configured. Please contact the application administrator.");
    }

    public String requireOutreachTestRecipient() {
        String recipient = environment.getProperty("app.email.test-recipient",
                environment.getProperty("OUTREACH_TEST_RECIPIENT", "")).trim();
        if (recipient.isBlank()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                    "OUTREACH_TEST_RECIPIENT_MISSING",
                    "OUTREACH_TEST_RECIPIENT is not configured. Sending is blocked.");
        }
        try {
            InternetAddress address = new InternetAddress(recipient);
            address.validate();
            if (!recipient.equals(address.getAddress())) throw invalidRecipient();
            return address.getAddress();
        } catch (AddressException exception) {
            throw invalidRecipient();
        }
    }

    public TestInboxStatus outreachTestInboxStatus() {
        try {
            requireOutreachTestRecipient();
            return new TestInboxStatus(true, null, null);
        } catch (ApiException exception) {
            return new TestInboxStatus(false, exception.code(), exception.getMessage());
        }
    }

    private ApiException invalidRecipient() {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,
                "OUTREACH_TEST_RECIPIENT_INVALID",
                "OUTREACH_TEST_RECIPIENT is not a valid email address. Sending is blocked.");
    }

    private void requireConfigured(String code, String message) {
        String host = environment.getProperty("spring.mail.host", "").trim();
        String username = environment.getProperty("spring.mail.username", "").trim();
        String password = environment.getProperty("spring.mail.password", "").trim();
        boolean incompleteCredentials = username.isEmpty() != password.isEmpty();
        if (host.isEmpty() || incompleteCredentials) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                    code, message);
        }
    }

    public record TestInboxStatus(boolean configured, String errorCode, String message) {}
}
