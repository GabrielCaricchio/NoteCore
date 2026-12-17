package com.noteservice.auth;

import com.noteservice.auth.dto.AuthResponse;
import com.noteservice.auth.dto.LoginRequest;
import com.noteservice.auth.dto.SignupRequest;
import com.noteservice.exception.AccountLockedException;
import com.noteservice.exception.BusinessRuleException;
import com.noteservice.model.AuditLog;
import com.noteservice.repository.AuditLogRepository;
import com.noteservice.user.User;
import com.noteservice.user.UserRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Locale;

@Service
public class AuthService {

    private static final int MAX_FAILED_ATTEMPTS = 5;
    private static final Duration LOCKOUT_DURATION = Duration.ofMinutes(15);

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;
    private final AuditLogRepository auditLogRepository;

    public AuthService(UserRepository userRepository,
                       PasswordEncoder passwordEncoder,
                       JwtUtil jwtUtil,
                       AuditLogRepository auditLogRepository) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtUtil = jwtUtil;
        this.auditLogRepository = auditLogRepository;
    }

    public AuthResponse register(SignupRequest request) {
        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new BusinessRuleException("Já existe uma conta com este e-mail.");
        }
        User user = new User(
                request.name().trim(),
                normalizedEmail,
                passwordEncoder.encode(request.password())
        );
        user = userRepository.save(user);
        auditLogRepository.save(new AuditLog(user.getId(), "REGISTER", "USER", user.getId(), "register_ok"));
        String token = jwtUtil.generateToken(user.getId(), user.getEmail(), user.getName());
        return new AuthResponse(token, user.getId(), user.getName(), user.getEmail());
    }

    public AuthResponse login(LoginRequest request) {
        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);
        User user = userRepository.findByEmailIgnoreCase(normalizedEmail).orElse(null);
        if (user == null) {
            auditLogRepository.save(new AuditLog(null, "LOGIN_FAILED", "USER", null, "email_not_found"));
            throw new BusinessRuleException("E-mail ou senha inválidos.");
        }

        LocalDateTime now = LocalDateTime.now();
        if (user.getLockedUntil() != null && user.getLockedUntil().isAfter(now)) {
            auditLogRepository.save(new AuditLog(user.getId(), "LOGIN_FAILED", "USER", user.getId(), "account_locked"));
            throw new AccountLockedException(
                    "Conta temporariamente bloqueada devido a múltiplas tentativas inválidas. Tente novamente mais tarde.");
        }

        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            int attempts;
            if (user.getLockedUntil() != null && !user.getLockedUntil().isAfter(now)) {
                attempts = 1;
                user.setLockedUntil(null);
            } else {
                attempts = user.getFailedLoginAttempts() + 1;
            }
            user.setFailedLoginAttempts(attempts);
            if (attempts >= MAX_FAILED_ATTEMPTS) {
                user.setLockedUntil(now.plus(LOCKOUT_DURATION));
            }
            userRepository.save(user);
            auditLogRepository.save(new AuditLog(
                    user.getId(), "LOGIN_FAILED", "USER", user.getId(), "invalid_credentials; attempts=" + attempts));
            throw new BusinessRuleException("E-mail ou senha inválidos.");
        }

        user.setFailedLoginAttempts(0);
        user.setLockedUntil(null);
        user.setLastLoginAt(now);
        userRepository.save(user);
        auditLogRepository.save(new AuditLog(user.getId(), "LOGIN_SUCCESS", "USER", user.getId(), "login_ok"));

        String token = jwtUtil.generateToken(user.getId(), user.getEmail(), user.getName());
        return new AuthResponse(token, user.getId(), user.getName(), user.getEmail());
    }
}
