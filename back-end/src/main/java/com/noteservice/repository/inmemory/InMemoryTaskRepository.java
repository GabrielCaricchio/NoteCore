package com.noteservice.repository.inmemory;

import com.noteservice.task.Task;
import com.noteservice.task.TaskRepository;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Repository
@Profile({"test", "demo"})
public class InMemoryTaskRepository implements TaskRepository {

    private final ConcurrentHashMap<Long, Task> store = new ConcurrentHashMap<>();
    private final InMemoryCounterRepository counterRepository;

    public InMemoryTaskRepository(InMemoryCounterRepository counterRepository) {
        this.counterRepository = counterRepository;
    }

    @Override
    public Task save(Task task) {
        LocalDateTime now = LocalDateTime.now();
        if (task.getId() == null) {
            task.setId(counterRepository.nextId("tasks"));
            if (task.getCreatedAt() == null) {
                task.setCreatedAt(now);
            }
        }
        task.setUpdatedAt(now);
        store.put(task.getId(), task);
        return task;
    }

    @Override
    public List<Task> findByUserIdOrderByCreatedAtDesc(Long userId) {
        if (userId == null) {
            return List.of();
        }
        return store.values().stream()
                .filter(t -> userId.equals(t.getUserId()))
                .sorted(Comparator.comparing(Task::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(Task::getId, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
    }

    @Override
    public Optional<Task> findByIdAndUserId(Long id, Long userId) {
        if (id == null || userId == null) {
            return Optional.empty();
        }
        Task task = store.get(id);
        if (task != null && userId.equals(task.getUserId())) {
            return Optional.of(task);
        }
        return Optional.empty();
    }

    @Override
    public void delete(Task task) {
        if (task != null && task.getId() != null) {
            store.remove(task.getId());
        }
    }

    public void clear() {
        store.clear();
    }
}
