package com.taskmanager.storage;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.taskmanager.model.User;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Реализация хранилища пользователей в памяти с сохранением в JSON.
 */
public class InMemoryUserStorage implements UserStorage {

    private final Map<Long, User> usersById = new ConcurrentHashMap<>();
    private final Map<String, Long> usernameIndex = new ConcurrentHashMap<>();   // username → id
    private final AtomicLong idGenerator = new AtomicLong(1);
    private final ObjectMapper objectMapper;
    private final Path persistenceFile;

    public InMemoryUserStorage() { this(null); }

    /** При заданном пути сохраняет каждое изменение атомарно в JSON. */
    public InMemoryUserStorage(Path persistenceFile) {
        this.persistenceFile = persistenceFile;
        this.objectMapper = new ObjectMapper();
    }

    @Override
    public synchronized User save(User user) {
        User toSave = user;

        if (toSave.id() == null) {
            toSave = toSave.withId(idGenerator.getAndIncrement());
        } else if (toSave.id() >= idGenerator.get()) {
            idGenerator.set(toSave.id() + 1);
        }

        User previous = usersById.get(toSave.id());
        if (previous != null && !previous.username().equalsIgnoreCase(toSave.username())) {
            usernameIndex.remove(previous.username().toLowerCase(), toSave.id());
        }

        Long existingId = usernameIndex.get(toSave.username().toLowerCase());
        if (existingId != null && !existingId.equals(toSave.id())) {
            throw new IllegalArgumentException(
                "Пользователь с именем '" + toSave.username() + "' уже существует");
        }

        usersById.put(toSave.id(), toSave);
        usernameIndex.put(toSave.username().toLowerCase(), toSave.id());
        persistIfConfigured();
        return toSave;
    }

    @Override
    public Optional<User> findById(Long id) {
        if (id == null) return Optional.empty();
        return Optional.ofNullable(usersById.get(id));
    }

    @Override
    public Optional<User> findByUsername(String username) {
        if (username == null || username.isBlank()) return Optional.empty();
        Long id = usernameIndex.get(username.toLowerCase());
        if (id == null) return Optional.empty();
        return Optional.ofNullable(usersById.get(id));
    }

    @Override
    public List<User> findAll() {
        return List.copyOf(usersById.values());
    }

    @Override
    public synchronized boolean delete(Long id) {
        if (id == null) return false;
        User removed = usersById.remove(id);
        if (removed != null) {
            usernameIndex.remove(removed.username().toLowerCase());
            persistIfConfigured();
            return true;
        }
        return false;
    }

    @Override
    public synchronized void saveToFile(String filename) {
        writeSnapshot(Path.of(filename));
    }

    private synchronized void persistIfConfigured() {
        if (persistenceFile != null) writeSnapshot(persistenceFile);
    }

    private void writeSnapshot(Path target) {
        try {
            Path parent = target.toAbsolutePath().getParent();
            if (parent != null) Files.createDirectories(parent);
            Path temp = target.resolveSibling(target.getFileName() + ".tmp");
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(temp.toFile(), usersById.values());
            try {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException ignored) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new RuntimeException("Не удалось сохранить пользователей: " + target, e);
        }
    }

    @Override
    public synchronized void loadFromFile(String filename) {
        File file = new File(filename);
        if (!file.exists()) {
            return;
        }
        try {
            User[] loaded = objectMapper.readValue(file, User[].class);
            for (User user : loaded) {
                usersById.put(user.id(), user);
                usernameIndex.put(user.username().toLowerCase(), user.id());
                if (user.id() >= idGenerator.get()) {
                    idGenerator.set(user.id() + 1);
                }
            }
        } catch (IOException e) {
            throw new RuntimeException("Не удалось загрузить пользователей: " + filename, e);
        }
    }

    public synchronized void clear() {
        usersById.clear();
        usernameIndex.clear();
        idGenerator.set(1);
        persistIfConfigured();
    }

    public int size() {
        return usersById.size();
    }
}