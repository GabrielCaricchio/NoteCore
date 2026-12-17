package com.noteservice;

import com.noteservice.repository.CounterRepository;
import com.noteservice.repository.inmemory.InMemoryStoreResetter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@org.springframework.test.context.ActiveProfiles("test")
class CounterRepositoryTest {

    @Autowired
    private CounterRepository counterRepository;

    @Autowired
    private InMemoryStoreResetter storeResetter;

    @BeforeEach
    void setUp() {
        storeResetter.clearAll();
    }

    @Test
    @DisplayName("Deve gerar sequência monotônica 1..N isolada por entidade")
    void deveGerarSequenciaMonotonicaPorEntidade() {
        assertEquals(1L, counterRepository.nextId("notes"));
        assertEquals(2L, counterRepository.nextId("notes"));
        assertEquals(3L, counterRepository.nextId("notes"));

        assertEquals(1L, counterRepository.nextId("users"));
        assertEquals(2L, counterRepository.nextId("users"));
    }

    @Test
    @DisplayName("Deve garantir sequência única sem duplicidade sob concorrência com ExecutorService")
    void deveGarantirSequenciaUnicaSobConcorrencia() throws Exception {
        int threads = 16;
        int totalCalls = 200;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);

        try {
            List<Future<Long>> futures = new ArrayList<>(totalCalls);
            for (int i = 0; i < totalCalls; i++) {
                final int idx = i;
                futures.add(executor.submit(() -> {
                    if (idx < threads) {
                        ready.countDown();
                    }
                    start.await(5, TimeUnit.SECONDS);
                    return counterRepository.nextId("notes");
                }));
            }

            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();

            List<Long> generated = new ArrayList<>(totalCalls);
            for (Future<Long> future : futures) {
                generated.add(future.get(10, TimeUnit.SECONDS));
            }

            Set<Long> unique = new HashSet<>(generated);
            assertEquals(totalCalls, unique.size(), "Não pode haver IDs duplicados sob concorrência");
            assertEquals(1L, Collections.min(unique));
            assertEquals((long) totalCalls, Collections.max(unique));
        } finally {
            executor.shutdownNow();
        }
    }
}
