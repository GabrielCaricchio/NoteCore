package com.noteservice.service;

import com.noteservice.model.AuditLog;
import com.noteservice.model.Note;
import com.noteservice.repository.AuditLogRepository;
import com.noteservice.repository.NoteRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

/**
 * Exclusão definitiva automática das notas que estão na lixeira há mais de N dias
 * (padrão: 30, configurável em notecore.trash.retention-days).
 */
@Service
public class TrashPurgeService {

    private static final Logger log = LoggerFactory.getLogger(TrashPurgeService.class);

    private final NoteRepository repository;
    private final AuditLogRepository auditLogRepository;
    private final long retentionDays;

    public TrashPurgeService(NoteRepository repository,
                             AuditLogRepository auditLogRepository,
                             @Value("${notecore.trash.retention-days:30}") long retentionDays) {
        this.repository = repository;
        this.auditLogRepository = auditLogRepository;
        this.retentionDays = retentionDays;
    }

    @Scheduled(initialDelayString = "${notecore.trash.purge-initial-delay-ms:60000}",
               fixedDelayString = "${notecore.trash.purge-interval-ms:3600000}")
    public void scheduledPurge() {
        int removed = purgeExpired(LocalDateTime.now());
        if (removed > 0) {
            log.info("Lixeira: {} nota(s) excluída(s) definitivamente após {} dias.", removed, retentionDays);
        }
    }

    public int purgeExpired(LocalDateTime now) {
        return purgeExpiredInternal(now, false);
    }

    public int purgeExpiredAndAudit(LocalDateTime now) {
        return purgeExpiredInternal(now, true);
    }

    private int purgeExpiredInternal(LocalDateTime now, boolean alwaysAudit) {
        List<Note> legacy = repository.findDeletedWithoutDeletedAt();
        for (Note note : legacy) {
            note.setDeletedAt(now);
            note.setPurgeAt(now.plusDays(retentionDays));
            repository.save(note);
        }

        List<Note> expired = repository.findExpiredTrash(now.toInstant(ZoneOffset.UTC));
        int count = expired.size();
        if (count > 0) {
            repository.deleteAll(expired);
        }
        if (alwaysAudit || count > 0) {
            auditLogRepository.save(new AuditLog(null, "TRASH_PURGE", "SYSTEM", null, "purgedCount=" + count));
        }
        return count;
    }
}
