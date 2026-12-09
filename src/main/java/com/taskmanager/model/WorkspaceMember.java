package com.taskmanager.model;

/** A user's role and optional display name scoped to one workspace. */
public record WorkspaceMember(Long workspaceId, Long userId, Role role, String displayName) {
    /** Backward-compatible constructor for persisted memberships created before display names existed. */
    public WorkspaceMember(Long workspaceId, Long userId, Role role) {
        this(workspaceId, userId, role, null);
    }

    public WorkspaceMember {
        if (workspaceId == null || workspaceId <= 0) throw new IllegalArgumentException("workspaceId должен быть положительным");
        if (userId == null || userId <= 0) throw new IllegalArgumentException("userId должен быть положительным");
        if (role == null) throw new IllegalArgumentException("Роль обязательна");
        if (displayName != null) {
            displayName = displayName.strip();
            if (displayName.isEmpty()) displayName = null;
            if (displayName != null && displayName.length() > 80) {
                throw new IllegalArgumentException("Отображаемое имя не может быть длиннее 80 символов");
            }
        }
    }

    public String effectiveDisplayName(String fallback) {
        return displayName == null ? fallback : displayName;
    }
}
