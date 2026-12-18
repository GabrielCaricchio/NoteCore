package com.noteservice.repository.firestore;

import com.google.cloud.firestore.DocumentSnapshot;
import com.google.cloud.firestore.Firestore;
import com.google.cloud.firestore.QuerySnapshot;
import com.noteservice.repository.CounterRepository;
import com.noteservice.user.User;
import com.noteservice.user.UserRepository;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

@Repository
@Profile("!test & !demo")
public class FirestoreUserRepository implements UserRepository {

    private static final String COLLECTION = "users";
    private final Firestore firestore;
    private final CounterRepository counterRepository;

    public FirestoreUserRepository(Firestore firestore, CounterRepository counterRepository) {
        this.firestore = firestore;
        this.counterRepository = counterRepository;
    }

    @Override
    public User save(User user) {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        if (user.getId() == null) {
            user.setId(counterRepository.nextId("users"));
            if (user.getCreatedAt() == null) {
                user.setCreatedAt(now);
            }
        }
        user.setUpdatedAt(now);
        String emailNorm = user.getEmail() != null ? user.getEmail().trim().toLowerCase(Locale.ROOT) : "";
        user.setEmail(emailNorm);

        Map<String, Object> data = new HashMap<>();
        data.put("id", user.getId());
        data.put("name", user.getName());
        data.put("email", emailNorm);
        data.put("emailLower", emailNorm);
        data.put("passwordHash", user.getPasswordHash());
        data.put("categoriesInitialized", user.isCategoriesInitialized());
        data.put("createdAt", FirestoreHelper.toTimestamp(user.getCreatedAt()));
        data.put("updatedAt", FirestoreHelper.toTimestamp(user.getUpdatedAt()));
        data.put("lastLoginAt", FirestoreHelper.toTimestamp(user.getLastLoginAt()));
        data.put("failedLoginAttempts", user.getFailedLoginAttempts());
        data.put("lockedUntil", FirestoreHelper.toTimestamp(user.getLockedUntil()));

        FirestoreHelper.await(firestore.collection(COLLECTION).document(String.valueOf(user.getId())).set(data));
        return user;
    }

    @Override
    public Optional<User> findById(Long id) {
        if (id == null) {
            return Optional.empty();
        }
        DocumentSnapshot doc = FirestoreHelper.await(
                firestore.collection(COLLECTION).document(String.valueOf(id)).get());
        if (!doc.exists()) {
            return Optional.empty();
        }
        return Optional.of(fromSnapshot(doc));
    }

    @Override
    public boolean existsById(Long id) {
        if (id == null) {
            return false;
        }
        DocumentSnapshot doc = FirestoreHelper.await(
                firestore.collection(COLLECTION).document(String.valueOf(id)).get());
        return doc.exists();
    }

    @Override
    public Optional<User> findByEmailIgnoreCase(String email) {
        if (email == null) {
            return Optional.empty();
        }
        String emailLower = email.trim().toLowerCase(Locale.ROOT);
        QuerySnapshot query = FirestoreHelper.await(
                firestore.collection(COLLECTION)
                        .whereEqualTo("emailLower", emailLower)
                        .limit(1)
                        .get());
        if (query.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(fromSnapshot(query.getDocuments().get(0)));
    }

    @Override
    public boolean existsByEmailIgnoreCase(String email) {
        return findByEmailIgnoreCase(email).isPresent();
    }

    private User fromSnapshot(DocumentSnapshot doc) {
        User user = new User();
        user.setId(doc.getLong("id") != null ? doc.getLong("id") : Long.parseLong(doc.getId()));
        user.setName(doc.getString("name"));
        user.setEmail(doc.getString("email"));
        user.setPasswordHash(doc.getString("passwordHash"));
        user.setCategoriesInitialized(Boolean.TRUE.equals(doc.getBoolean("categoriesInitialized")));
        user.setCreatedAt(FirestoreHelper.toLocalDateTime(doc.getTimestamp("createdAt")));
        user.setUpdatedAt(FirestoreHelper.toLocalDateTime(doc.getTimestamp("updatedAt")));
        user.setLastLoginAt(FirestoreHelper.toLocalDateTime(doc.getTimestamp("lastLoginAt")));
        Long failed = doc.getLong("failedLoginAttempts");
        user.setFailedLoginAttempts(failed != null ? failed.intValue() : 0);
        user.setLockedUntil(FirestoreHelper.toLocalDateTime(doc.getTimestamp("lockedUntil")));
        return user;
    }
}
