package com.noteservice.controller;

import com.noteservice.dto.ErrorResponse;
import com.noteservice.service.TrashPurgeService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/internal")
public class InternalCronController {

    private final TrashPurgeService trashPurgeService;
    private final String cronSecret;

    public InternalCronController(TrashPurgeService trashPurgeService,
                                  @Value("${notecore.cron.secret:}") String cronSecret) {
        this.trashPurgeService = trashPurgeService;
        this.cronSecret = cronSecret;
    }

    @RequestMapping(value = "/purge-trash", method = {RequestMethod.POST, RequestMethod.GET})
    public ResponseEntity<?> purgeTrash(@RequestHeader(value = "Authorization", required = false) String authorization) {
        if (!isValidCronToken(authorization)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(ErrorResponse.of(HttpStatus.UNAUTHORIZED.value(), "Unauthorized", List.of("Token de cron inválido.")));
        }

        int purgedCount = trashPurgeService.purgeExpiredAndAudit(LocalDateTime.now());
        return ResponseEntity.ok(Map.of(
                "purgedCount", purgedCount,
                "executedAt", Instant.now().toString()
        ));
    }

    private boolean isValidCronToken(String authorization) {
        if (cronSecret == null || cronSecret.isBlank() || authorization == null || !authorization.startsWith("Bearer ")) {
            return false;
        }
        String provided = authorization.substring(7);
        return MessageDigest.isEqual(
                provided.getBytes(StandardCharsets.UTF_8),
                cronSecret.getBytes(StandardCharsets.UTF_8));
    }
}
