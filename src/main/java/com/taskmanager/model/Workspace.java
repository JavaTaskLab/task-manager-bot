package com.taskmanager.model;

/** Изолированное личное или групповое рабочее пространство VK. */
public record Workspace(Long id, String name, Long vkPeerId, Type type, Long ownerId) {
    public enum Type { PERSONAL, GROUP }

    public Workspace {
        if (id == null || id <= 0) throw new IllegalArgumentException("id пространства должен быть положительным");
        if (name == null || name.isBlank()) throw new IllegalArgumentException("Название пространства обязательно");
        if (vkPeerId == null || vkPeerId <= 0) throw new IllegalArgumentException("vkPeerId должен быть положительным");
        if (type == null) throw new IllegalArgumentException("Тип пространства обязателен");
        if (ownerId == null || ownerId <= 0) throw new IllegalArgumentException("ownerId должен быть положительным");
    }
}
