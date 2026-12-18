package com.noteservice.repository.firestore;

import com.google.cloud.firestore.DocumentReference;
import com.google.cloud.firestore.DocumentSnapshot;
import com.google.cloud.firestore.Firestore;
import com.noteservice.repository.CounterRepository;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import java.util.Map;

@Repository
@Profile("!test & !demo")
public class FirestoreCounterRepository implements CounterRepository {

    private static final String COLLECTION = "counters";
    private final Firestore firestore;

    public FirestoreCounterRepository(Firestore firestore) {
        this.firestore = firestore;
    }

    @Override
    public long nextId(String entityName) {
        DocumentReference docRef = firestore.collection(COLLECTION).document(entityName);
        return FirestoreHelper.await(firestore.runTransaction(tx -> {
            DocumentSnapshot snapshot = tx.get(docRef).get();
            Long current = snapshot.exists() ? snapshot.getLong("value") : null;
            long next = (current == null) ? 1L : current + 1L;
            tx.set(docRef, Map.of("value", next));
            return next;
        }));
    }
}
