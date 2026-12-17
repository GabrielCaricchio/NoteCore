package com.noteservice.task;

import com.noteservice.exception.BusinessRuleException;
import com.noteservice.model.AuditLog;
import com.noteservice.repository.AuditLogRepository;
import com.noteservice.task.dto.TaskRequest;
import com.noteservice.task.dto.TaskResponse;
import com.noteservice.user.User;
import com.noteservice.user.UserRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class TaskService {

    private final TaskRepository taskRepository;
    private final UserRepository userRepository;
    private final AuditLogRepository auditLogRepository;

    public TaskService(TaskRepository taskRepository,
                       UserRepository userRepository,
                       AuditLogRepository auditLogRepository) {
        this.taskRepository = taskRepository;
        this.userRepository = userRepository;
        this.auditLogRepository = auditLogRepository;
    }

    private User getUser(Long userId) {
        if (userId == null || userId <= 0) {
            throw new AccessDeniedException("Usuário autenticado é obrigatório.");
        }
        return userRepository.findById(userId)
                .orElseThrow(() -> new BusinessRuleException("Usuário não encontrado."));
    }

    private TaskResponse toResponse(Task task) {
        return new TaskResponse(
                task.getId(),
                task.getTitle(),
                task.getRelatedNoteId(),
                task.getDate(),
                task.getStatus(),
                task.getCreatedAt(),
                task.getUpdatedAt()
        );
    }

    public List<TaskResponse> findAll(Long userId) {
        User user = getUser(userId);
        return taskRepository.findByUserIdOrderByCreatedAtDesc(user.getId())
                .stream()
                .map(this::toResponse)
                .toList();
    }

    public TaskResponse findById(Long id, Long userId) {
        User user = getUser(userId);
        Task task = taskRepository.findByIdAndUserId(id, user.getId())
                .orElseThrow(() -> new BusinessRuleException("Tarefa não encontrada (" + id + ")"));
        return toResponse(task);
    }

    public TaskResponse create(TaskRequest request, Long userId) {
        User user = getUser(userId);
        Task task = new Task(
                request.title().trim(),
                request.relatedNoteId(),
                request.date(),
                request.status() != null ? request.status() : "pendente",
                user
        );
        Task saved = taskRepository.save(task);
        auditLogRepository.save(new AuditLog(
                user.getId(), "TASK_CREATE", "TASK", saved.getId(), "title=" + saved.getTitle()));
        return toResponse(saved);
    }

    public TaskResponse update(Long id, TaskRequest request, Long userId) {
        User user = getUser(userId);
        Task task = taskRepository.findByIdAndUserId(id, user.getId())
                .orElseThrow(() -> new BusinessRuleException("Tarefa não encontrada (" + id + ")"));
        if (request.title() != null && !request.title().isBlank()) {
            task.setTitle(request.title().trim());
        }
        if (request.relatedNoteId() != null) {
            task.setRelatedNoteId(request.relatedNoteId());
        }
        if (request.date() != null) {
            task.setDate(request.date());
        }
        if (request.status() != null && !request.status().isBlank()) {
            task.setStatus(request.status());
        }
        Task saved = taskRepository.save(task);
        auditLogRepository.save(new AuditLog(
                user.getId(), "TASK_UPDATE", "TASK", saved.getId(), "status=" + saved.getStatus()));
        return toResponse(saved);
    }

    public void delete(Long id, Long userId) {
        User user = getUser(userId);
        Task task = taskRepository.findByIdAndUserId(id, user.getId())
                .orElseThrow(() -> new BusinessRuleException("Tarefa não encontrada (" + id + ")"));
        taskRepository.delete(task);
        auditLogRepository.save(new AuditLog(
                user.getId(), "TASK_DELETE", "TASK", id, "deleted"));
    }
}
