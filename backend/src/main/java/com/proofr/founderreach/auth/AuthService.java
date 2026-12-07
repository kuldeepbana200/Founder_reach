package com.proofr.founderreach.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.List;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AuthService {
    private final AppUserRepository users;
    private final PasswordResetTokenRepository resetTokens;
    private final PasswordEncoder passwordEncoder;
    private final JavaMailSender mailSender;
    private final Environment environment;
    private final SecureRandom secureRandom = new SecureRandom();

    public AuthService(AppUserRepository users, PasswordResetTokenRepository resetTokens,
                       PasswordEncoder passwordEncoder, JavaMailSender mailSender,
                       Environment environment) {
        this.users = users;
        this.resetTokens = resetTokens;
        this.passwordEncoder = passwordEncoder;
        this.mailSender = mailSender;
        this.environment = environment;
    }

    @Transactional
    public AuthDtos.AuthUser signup(AuthDtos.SignupRequest request) {
        if (!request.password().equals(request.confirmPassword())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Passwords do not match.");
        }
        validatePassword(request.password());
        String normalizedEmail = AppUser.normalizeEmail(request.email());
        if (users.existsByNormalizedEmail(normalizedEmail)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "An account with this email already exists.");
        }
        AppUser user = new AppUser(request.fullName(), request.email(), passwordEncoder.encode(request.password()));
        user = users.save(user);
        return toAuthUser(user);
    }

    @Transactional
    public void forgotPassword(AuthDtos.ForgotPasswordRequest request) {
        String normalizedEmail = AppUser.normalizeEmail(request.email());
        users.findByNormalizedEmail(normalizedEmail).ifPresent(user -> {
            byte[] random = new byte[32];
            secureRandom.nextBytes(random);
            String token = Base64.getUrlEncoder().withoutPadding().encodeToString(random);
            String tokenHash = hashToken(token);
            resetTokens.findByUserAndUsedAtIsNull(user).forEach(resetTokens::delete);
            resetTokens.save(new PasswordResetToken(user, tokenHash, OffsetDateTime.now().plusMinutes(30)));

            String host = environment.getProperty("spring.mail.host", "").trim();
            if (host.isEmpty()) return;
            String baseUrl = environment.getProperty("FRONTEND_BASE_URL",
                    environment.getProperty("frontend.base-url", "http://localhost:5173")).replaceAll("/+$", "");
            String resetUrl = baseUrl + "/reset-password?token=" + token;
            try {
                SimpleMailMessage message = new SimpleMailMessage();
                message.setTo(user.getEmail());
                message.setSubject("Reset your FounderReach password");
                message.setText("Use this link to reset your password within 30 minutes:\n\n" + resetUrl
                        + "\n\nIf you did not request this, you can ignore this email.");
                String from = environment.getProperty("spring.mail.username", "").trim();
                if (!from.isBlank()) message.setFrom(from);
                mailSender.send(message);
            } catch (Exception ignored) {
                // The API intentionally remains generic and no sensitive failure details are returned.
            }
        });
    }

    @Transactional
    public void resetPassword(AuthDtos.ResetPasswordRequest request) {
        if (!request.password().equals(request.confirmPassword())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Passwords do not match.");
        }
        validatePassword(request.password());
        String tokenHash = hashToken(request.token());
        PasswordResetToken resetToken = resetTokens.findByTokenHashAndUsedAtIsNull(tokenHash)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "This reset link is invalid or has already been used."));
        if (resetToken.getExpiresAt().isBefore(OffsetDateTime.now())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "This reset link has expired.");
        }
        AppUser user = resetToken.getUser();
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        users.save(user);
        resetToken.markUsed();
        resetTokens.save(resetToken);
        for (PasswordResetToken other : resetTokens.findByUserAndUsedAtIsNull(user)) {
            other.markUsed();
            resetTokens.save(other);
        }
    }

    public static String hashToken(String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(token.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte value : hash) hex.append(String.format("%02x", value));
            return hex.toString();
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is unavailable", ex);
        }
    }

    private static void validatePassword(String password) {
        if (password.length() < 8 || !password.matches(".*[A-Z].*")
                || !password.matches(".*[a-z].*") || !password.matches(".*\\d.*")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Password must be at least 8 characters and include uppercase, lowercase, and a number.");
        }
    }

    public static AuthDtos.AuthUser toAuthUser(AppUser user) {
        return new AuthDtos.AuthUser(user.getId(), user.getFullName(), user.getEmail());
    }
}
