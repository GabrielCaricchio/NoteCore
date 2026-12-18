package com.noteservice.repository.inmemory;

import com.noteservice.repository.CounterRepository;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

@Repository
@Profile({"test", "demo"})
public class InMemoryCounterRepository implements CounterRepository {

    private final ConcurrentHashMap<String, AtomicLong> counters = new ConcurrentHashMap<>();

    @Override
    public long nextId(String entityName) {
        return counters.computeIfAbsent(entityName, k -> new AtomicLong(0)).incrementAndGet();
    }

    public void clear() {
        counters.clear();
    }
}
