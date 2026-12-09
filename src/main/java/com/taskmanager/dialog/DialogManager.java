package com.taskmanager.dialog;

import com.taskmanager.dialog.command.CommandParser;
import com.taskmanager.dialog.command.CommandType;
import com.taskmanager.model.*;
import com.taskmanager.service.TaskService;
import com.taskmanager.service.UserService;
import com.taskmanager.util.Messages;
import com.taskmanager.workspace.WorkspaceService;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

public class DialogManager {

    private final TaskService taskService;
    private final UserService userService;
    private final WorkspaceService workspaceService;
    private final com.taskmanager.model.Workspace workspace;
    private final Role contextRole;

    public DialogManager(TaskService taskService, UserService userService) {
        this(taskService, userService, null, null, null);
    }

    public DialogManager(TaskService taskService, UserService userService,
                         WorkspaceService workspaceService,
                         com.taskmanager.model.Workspace workspace, Role contextRole) {
        this.taskService = taskService;
        this.userService = userService;
        this.workspaceService = workspaceService;
        this.workspace = workspace;
        this.contextRole = contextRole;
    }

    /**
     * Перегрузка для обратной совместимости: старый код (и существующие тесты
     * DialogManagerTest.java) может вызывать processCommand(userId, rawInput)
     * без явного указания CommandType.
     */
    public String processCommand(Long userId, String rawInput) {
        CommandType type = CommandParser.fromButtonText(rawInput);
        return processCommand(userId, type, rawInput);
    }

    public String processCommand(Long userId, CommandType type, String rawInput) {
        if (userService.findById(userId) == null) {
            userService.getOrCreate(userId, "user_" + userId, null);
        }

        String[] parts = (rawInput != null && !rawInput.isBlank())
                ? rawInput.strip().split("\\s+")
                : new String[0];

        try {
            return switch (type) {
                case START, HELP -> getHelp();
                case CREATE      -> handleCreate(parts, userId);
                case DESCRIBE    -> handleDescribe(parts, userId);
                case ASSIGN      -> handleAssign(parts, userId);
                case STATUS      -> handleStatus(parts, userId);
                case MY_TASKS    -> handleMyTasks(userId);
                case DEADLINE    -> handleDeadline(parts, userId);
                case OVERDUE     -> handleOverdue();
                case LIST        -> handleList();
                case SHOW        -> handleShow(parts);
                case SUBTASK     -> handleSubtask(parts, userId);
                case DEPEND      -> handleDepend(parts, userId);
                case WHOAMI      -> handleWhoami(userId);
                case WORKSPACE   -> handleWorkspace();
                case MEMBERS     -> handleMembers();
                case INVITE      -> handleInvite(parts, userId);
                case ROLE        -> handleRole(parts, userId);
                case REMOVE      -> handleRemove(parts, userId);
                case LEAVE       -> handleLeave(userId);
                case MYROLE      -> handleMyRole(userId);
                case MYNAME      -> handleMyName(parts, userId);
                case RENAME      -> handleRename(parts, userId);
                case DELETE      -> handleDelete(parts, userId);
                case RESTORE     -> handleRestore(parts, userId);
                case ARCHIVED    -> handleArchived(userId);
                case PURGE       -> handlePurge(parts, userId);
                case UNKNOWN     -> Messages.get("dialog.unknown_command",
                        parts.length > 0 ? parts[0] : "");
            };
        } catch (Exception e) {
            String msg = e.getMessage();
            return Messages.get("dialog.error",
                    msg != null ? msg : e.getClass().getSimpleName());
        }
    }

    private String getHelp() {
        return Messages.get("dialog.help", statusList());
    }

    private String statusList() {
        StringBuilder sb = new StringBuilder();
        for (TaskStatus s : TaskStatus.values()) {
            sb.append(s.name().toLowerCase()).append(", ");
        }
        return sb.substring(0, sb.length() - 2);
    }

    private String handleCreate(String[] parts, Long userId) {
        String rest = String.join(" ", Arrays.copyOfRange(parts, 1, parts.length));
        List<String> args = extractQuoted(rest);

        if (args.isEmpty()) {
            return Messages.get("dialog.create_usage");
        }

        String title = args.get(0);
        String description = args.size() > 1 ? args.get(1) : null;

        Task task = (description != null)
                ? taskService.createTask(title, description, userId)
                : taskService.createTask(title, userId);

        return (description != null)
                ? Messages.get("dialog.create_success_desc", task.id(), task.title(), description)
                : Messages.get("dialog.create_success", task.id(), task.title());
    }

    private String handleDescribe(String[] parts, Long userId) {
        if (parts.length < 3) {
            return Messages.get("dialog.describe_usage");
        }
        Long taskId = Long.parseLong(parts[1]);
        String rest = String.join(" ", Arrays.copyOfRange(parts, 2, parts.length));
        List<String> args = extractQuoted(rest);

        if (args.isEmpty()) {
            return Messages.get("dialog.describe_quotes");
        }

        Task task = taskService.setDescription(taskId, args.get(0), userId);
        return Messages.get("dialog.describe_success", task.id());
    }

    private List<String> extractQuoted(String input) {
        List<String> result = new ArrayList<>();
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\"([^\"]*)\"")
                .matcher(input);
        while (m.find()) {
            result.add(m.group(1));
        }
        if (result.isEmpty()) {
            String trimmed = input.strip();
            if (!trimmed.isEmpty()) result.add(trimmed);
        }
        return result;
    }

    
    private String handleAssign(String[] parts, Long userId) {
        if (parts.length < 3) {
            return Messages.get("dialog.assign_usage");
        }

        Long taskId = Long.parseLong(parts[1]);

        // Собираем аргумент целиком, чтобы поддерживать имена с пробелами
        String raw = String.join(" ",
                Arrays.copyOfRange(parts, 2, parts.length)).strip();

        List<String> quoted = extractQuoted(raw);
        String assigneeRef = quoted.isEmpty() ? raw : quoted.get(0);

        if (assigneeRef.startsWith("@")) {
            assigneeRef = assigneeRef.substring(1);
        }

        if (assigneeRef.startsWith("id")
                && assigneeRef.substring(2).matches("\\d+")) {
            assigneeRef = assigneeRef.substring(2);
        }

        User assignee = resolveAssignee(assigneeRef);

        if (assignee == null) {
            return Messages.get("dialog.assign_user_not_found", assigneeRef);
        }

        Task task = taskService.assignTask(
                taskId, assignee.id(), userId
        );

        return Messages.get(
                "dialog.assign_success",
                task.title(),
                displayNameOf(assignee.id()),
                String.valueOf(assignee.id())
        );
    }

    private User resolveAssignee(String ref) {
        // Поиск по VK ID
        if (ref.matches("\\d+")) {
            return userService.findById(Long.parseLong(ref));
        }

        // В старом режиме без рабочего пространства
        if (workspaceService == null || workspace == null) {
            return userService.findByUsername(ref);
        }

        String normalized = normalizeMemberName(ref);

        // Ищем исключительно среди участников текущего пространства
        List<WorkspaceMember> matches = workspaceService.members(workspace.id())
                .stream()
                .filter(member -> {
                    User user = userService.findById(member.userId());
                    if (user == null) return false;

                    String displayName = member.effectiveDisplayName(user.username());

                    return normalizeMemberName(displayName).equals(normalized)
                            || normalizeMemberName(user.username()).equals(normalized);
                })
                .toList();

        if (matches.size() > 1) {
            String candidates = matches.stream()
                    .map(member -> {
                        User user = userService.findById(member.userId());
                        return member.effectiveDisplayName(user.username())
                                + " (VK ID: " + member.userId() + ")";
                    })
                    .collect(Collectors.joining("\n"));

            throw new IllegalArgumentException(
                    Messages.get("dialog.assign_name_ambiguous", ref, candidates)
            );
        }

        if (matches.size() == 1) {
            return userService.findById(matches.get(0).userId());
        }

        return null;
    }

    private String normalizeMemberName(String value) {
        return value == null
                ? ""
                : value.strip().replaceAll("\\s+", " ")
                        .toLowerCase(Locale.ROOT);
    }


    private String handleStatus(String[] parts, Long userId) {
        if (parts.length < 3) {
            return Messages.get("dialog.status_usage", statusList());
        }
        Long taskId = Long.parseLong(parts[1]);
        TaskStatus status = TaskStatus.fromString(parts[2]);

        Task task = taskService.changeStatus(taskId, status, userId);
        return Messages.get("dialog.status_success", task.title(), status.getDisplayName());
    }

    private String handleMyTasks(Long userId) {
        var tasks = taskService.getMyTasks(userId);
        if (tasks.isEmpty()) {
            return Messages.get("dialog.my_tasks_empty");
        }

        StringBuilder sb = new StringBuilder(Messages.get("dialog.my_tasks_header"));
        for (Task t : tasks) {
            sb.append(Messages.get("dialog.my_tasks_item",
                    t.id(), t.title(), t.status().getDisplayName()));
            if (t.deadline() != null) {
                sb.append(Messages.get("dialog.my_tasks_deadline",
                        t.deadline().toLocalDate()));
            }
            sb.append("\n");
        }
        return sb.toString();
    }

    private String handleDeadline(String[] parts, Long userId) {
        if (parts.length < 3) {
            return Messages.get("dialog.deadline_usage");
        }
        Long taskId = Long.parseLong(parts[1]);
        LocalDateTime deadline = LocalDate.parse(parts[2]).atStartOfDay();

        Task task = taskService.setDeadline(taskId, deadline, userId);
        return Messages.get("dialog.deadline_success", task.title(), parts[2]);
    }

    private String handleOverdue() {
        var tasks = taskService.getOverdueTasks(LocalDateTime.now());
        if (tasks.isEmpty()) {
            return Messages.get("dialog.overdue_empty");
        }

        StringBuilder sb = new StringBuilder(Messages.get("dialog.overdue_header"));
        for (Task t : tasks) {
            sb.append(Messages.get("dialog.overdue_item",
                    t.id(), t.title(), t.deadline().toLocalDate()));
            sb.append("\n");
        }
        return sb.toString();
    }

    private String handleList() {
        var allTasks = taskService.getAllTasks();
        if (allTasks.isEmpty()) return Messages.get("dialog.list_empty");

        Set<Long> subtaskIds = allTasks.stream()
                .flatMap(t -> t.subtaskIds().stream())
                .collect(Collectors.toSet());

        List<Task> roots = allTasks.stream()
                .filter(t -> !subtaskIds.contains(t.id()))
                .sorted(Comparator.comparing(Task::id))
                .toList();

        StringBuilder sb = new StringBuilder(Messages.get("dialog.list_header"));

        for (int i = 0; i < roots.size(); i++) {
            appendTaskTree(sb, roots.get(i), "", true, true, allTasks);
            if (i < roots.size() - 1) sb.append("\n");
        }
        return sb.toString().stripTrailing();
    }

    private void appendTaskTree(StringBuilder sb, Task task, String prefix,
                                boolean isLast, boolean isRoot, List<Task> allTasks) {

        String branch = isRoot ? "📌 " : (isLast ? "└── " : "├── ");
        sb.append(prefix).append(branch)
                .append("#").append(task.id()).append(". ")
                .append(task.title())
                .append(" [").append(task.status().getDisplayName()).append("]");

        if (task.assigneeId() != null) {
            User u = userService.findById(task.assigneeId());
            if (u != null) {
                sb.append(" → ")
                .append(displayNameOf(task.assigneeId()))
                .append(" (VK ID: ")
                .append(String.valueOf(task.assigneeId()))
                .append(")");
            }
        }
        if (task.deadline() != null) {
            sb.append(" ⏰ ").append(task.deadline().toLocalDate());
        }
        sb.append("\n");

        List<Long> subtaskIdList = task.subtaskIds();
        if (subtaskIdList.isEmpty()) return;

        String childPrefix = isRoot ? "" : prefix + (isLast ? "    " : "│   ");

        for (int i = 0; i < subtaskIdList.size(); i++) {
            Long childId = subtaskIdList.get(i);
            boolean childIsLast = (i == subtaskIdList.size() - 1);

            allTasks.stream()
                    .filter(t -> t.id().equals(childId))
                    .findFirst()
                    .ifPresent(child -> appendTaskTree(
                            sb, child, childPrefix, childIsLast, false, allTasks));
        }
    }

    private String handleShow(String[] parts) {
        if (parts.length < 2) {
            return Messages.get("dialog.show_usage");
        }
        Long taskId = Long.parseLong(parts[1]);
        Task task = taskService.getTask(taskId);
        return formatTask(task);
    }

    private String formatTask(Task t) {
        StringBuilder sb = new StringBuilder();
        sb.append(Messages.get("dialog.show_header",
                t.id(),
                t.title(),
                t.description() != null ? t.description() : "-",
                t.status().getDisplayName(),
                usernameOf(t.creatorId())
        ));
        if (t.assigneeId() != null) {
            sb.append(Messages.get("dialog.show_assignee",
                usernameOf(t.assigneeId()),
                String.valueOf(t.assigneeId())));
        }
        if (t.deadline() != null) {
            sb.append(Messages.get("dialog.show_deadline",
                    t.deadline().toLocalDate()));
        }
        sb.append(Messages.get("dialog.show_created",
                t.createdAt().toLocalDate()));

        if (t.hasSubtasks()) {
            sb.append(Messages.get("dialog.show_subtasks"));
            for (Long id : t.subtaskIds()) sb.append("#").append(id).append(" ");
            sb.append("\n");
        }
        if (t.isBlocked()) {
            sb.append(Messages.get("dialog.show_blocked"));
            for (Long id : t.blockedByIds()) sb.append("#").append(id).append(" ");
            sb.append("\n");
        }
        return sb.toString();
    }

    private String handleSubtask(String[] parts, Long userId) {
        if (parts.length < 3) {
            return Messages.get("dialog.subtask_usage");
        }
        Long parentId = Long.parseLong(parts[1]);
        Long childId = Long.parseLong(parts[2]);
        taskService.addSubtask(parentId, childId, userId);
        return Messages.get("dialog.subtask_success", childId, parentId);
    }

    private String handleDepend(String[] parts, Long userId) {
        if (parts.length < 3) {
            return Messages.get("dialog.depend_usage");
        }
        Long taskId = Long.parseLong(parts[1]);
        Long dependsOnId = Long.parseLong(parts[2]);
        taskService.addDependency(taskId, dependsOnId, userId);
        return Messages.get("dialog.depend_success", taskId, dependsOnId);
    }

    private String handleWhoami(Long userId) {
        User user = userService.findById(userId);
        if (user == null) {
            return Messages.get("dialog.whoami_unknown");
        }
        Role role = contextRole != null ? contextRole : user.role();
        return Messages.get("dialog.whoami",
            String.valueOf(user.id()),
            displayNameOf(user.id()),
            roleName(role));
    }

    private String handleWorkspace() {
        requireWorkspaceContext();
        String type = workspace.type() == Workspace.Type.GROUP
                ? Messages.get("dialog.workspace_type_group")
                : Messages.get("dialog.workspace_type_personal");
        return Messages.get("dialog.workspace_info", workspace.name(), type, workspace.id(),
                workspaceService.members(workspace.id()).size());
    }

    private String handleMembers() {
        requireWorkspaceContext();
        List<WorkspaceMember> members = workspaceService.members(workspace.id());
        if (members.isEmpty()) return Messages.get("dialog.workspace_members_empty");
        StringBuilder sb = new StringBuilder(Messages.get("dialog.workspace_members_header")).append("\n");
        for (WorkspaceMember member : members) {
            User user = userService.findById(member.userId());
            String username = member.effectiveDisplayName(user == null ? "user_" + member.userId() : user.username());
            sb.append(Messages.get("dialog.workspace_member_line",
                username,
                String.valueOf(member.userId()),
                roleName(member.role()))).append("\n");
        }
        return sb.toString().stripTrailing();
    }

    private String handleMyName(String[] parts, Long actorId) {
        requireWorkspaceContext();
        if (parts.length < 2) return Messages.get("dialog.workspace_myname_usage");
        String value = quotedOrJoined(parts, 1);
        var updated = workspaceService.renameMember(workspace.id(), actorId, actorId, value);
        return Messages.get("dialog.workspace_myname_success", updated.displayName());
    }

    private String handleRename(String[] parts, Long actorId) {
        requireWorkspaceContext();
        if (parts.length < 3) return Messages.get("dialog.workspace_rename_usage");
        User target = resolveMemberTarget(parts[1], false);
        long targetId = target.id();
        String value = quotedOrJoined(parts, 2);
        var updated = workspaceService.renameMember(workspace.id(), actorId, targetId, value);
        String fallback = target == null ? "user_" + targetId : target.username();
        return Messages.get("dialog.workspace_rename_success",
            updated.effectiveDisplayName(fallback),
            String.valueOf(targetId));
    }

    private String quotedOrJoined(String[] parts, int from) {
        String rest = String.join(" ", Arrays.copyOfRange(parts, from, parts.length)).strip();
        List<String> quoted = extractQuoted(rest);
        return quoted.isEmpty() ? rest : quoted.get(0);
    }

    private String handleDelete(String[] parts, Long actorId) {
        if (parts.length < 2) return Messages.get("dialog.task_delete_usage");
        long taskId = Long.parseLong(parts[1]);
        Task archived = taskService.archiveTask(taskId, actorId);
        return Messages.get("dialog.task_archived_success", archived.id(), archived.title());
    }

    private String handleRestore(String[] parts, Long actorId) {
        if (parts.length < 2) return Messages.get("dialog.task_restore_usage");
        long taskId = Long.parseLong(parts[1]);
        Task restored = taskService.restoreTask(taskId, actorId);
        return Messages.get("dialog.task_restored_success", restored.id(), restored.title());
    }

    private String handleArchived(Long actorId) {
        List<Task> archived = taskService.getArchivedTasks(actorId);
        if (archived.isEmpty()) return Messages.get("dialog.task_archive_empty");
        StringBuilder sb = new StringBuilder(Messages.get("dialog.task_archive_header")).append("\n");
        for (Task task : archived) {
            sb.append(Messages.get("dialog.task_archive_item", task.id(), task.title())).append("\n");
        }
        return sb.toString().stripTrailing();
    }

    /** Two-step permanent deletion: preview first, then an explicit confirmation action. */
    private String handlePurge(String[] parts, Long actorId) {
        if (parts.length < 2) return Messages.get("dialog.task_purge_usage");
        long taskId = Long.parseLong(parts[1]);
        if (parts.length == 2) {
            Task task = taskService.getArchivedTaskForPurge(taskId, actorId);
            return Messages.get("dialog.task_purge_confirm", task.id(), task.title(), task.id());
        }

        String action = parts[2].toLowerCase(Locale.ROOT);
        if ("cancel".equals(action)) {
            return Messages.get("dialog.task_purge_cancelled");
        }
        if (!"confirm".equals(action)) return Messages.get("dialog.task_purge_usage");

        Task deleted = taskService.purgeArchivedTask(taskId, actorId);
        return Messages.get("dialog.task_purge_success", deleted.id(), deleted.title());
    }

    private String handleInvite(String[] parts, Long actorId) {
        if (parts.length < 2) return Messages.get("dialog.workspace_invite_usage");
        requireGroupContext();
        User target = resolveMemberTarget(parts[1], true);
        var member = workspaceService.addMember(workspace.id(), actorId, target.id(), Role.EXECUTOR);
        return Messages.get("dialog.workspace_invite_success", displayNameOf(target.id()), roleName(member.role()));
    }

    private String handleRole(String[] parts, Long actorId) {
        if (parts.length < 3) return Messages.get("dialog.workspace_role_usage");
        requireGroupContext();
        User target = resolveMemberTarget(parts[1], false);
        Role role = Role.fromString(parts[2]);
        var updated = workspaceService.setRole(workspace.id(), actorId, target.id(), role);
        return Messages.get("dialog.workspace_role_success", displayNameOf(target.id()), roleName(updated.role()));
    }

    private String handleRemove(String[] parts, Long actorId) {
        if (parts.length < 2) return Messages.get("dialog.workspace_remove_usage");
        requireGroupContext();
        User target = resolveMemberTarget(parts[1], false);
        String targetName = displayNameOf(target.id());
        workspaceService.removeMember(workspace.id(), actorId, target.id());
        return Messages.get("dialog.workspace_remove_success", targetName);
    }

    private String handleLeave(Long userId) {
        requireWorkspaceContext();
        workspaceService.leave(workspace.id(), userId);
        return Messages.get("dialog.workspace_leave_success");
    }

    private String handleMyRole(Long userId) {
        requireWorkspaceContext();
        var member = workspaceService.member(workspace.id(), userId);
        if (member == null) return Messages.get("dialog.workspace_not_member_short");
        return Messages.get("dialog.workspace_my_role", roleName(member.role()));
    }

    private void requireWorkspaceContext() {
        if (workspace == null || workspaceService == null) {
            throw new IllegalStateException(Messages.get("dialog.workspace_not_available"));
        }
    }

    private void requireGroupContext() {
        requireWorkspaceContext();
        if (workspace.type() != Workspace.Type.GROUP) {
            throw new IllegalStateException(Messages.get("dialog.workspace_group_only"));
        }
    }

    private User resolveMemberTarget(String raw, boolean createIfMissing) {
        String ref = raw.startsWith("@") ? raw.substring(1) : raw;
        if (ref.startsWith("id") && ref.substring(2).matches("\\d+")) ref = ref.substring(2);
        User target = ref.matches("\\d+")
                ? userService.findById(Long.parseLong(ref))
                : userService.findByUsername(ref);
        if (target == null && createIfMissing && ref.matches("\\d+")) {
            long vkId = Long.parseLong(ref);
            target = userService.getOrCreate(vkId, "user_" + vkId, Role.EXECUTOR);
        }
        if (target == null) throw new IllegalArgumentException(Messages.get("dialog.workspace_target_not_found", raw));
        return target;
    }

    private String roleName(Role role) {
        return Messages.get("role." + role.name().toLowerCase());
    }

    private String displayNameOf(Long userId) {
        User user = userService.findById(userId);
        String fallback = user != null ? user.username() : "user_" + userId;
        if (workspaceService != null && workspace != null) {
            WorkspaceMember member = workspaceService.member(workspace.id(), userId);
            if (member != null) return member.effectiveDisplayName(fallback);
        }
        return fallback;
    }

    private String usernameOf(Long userId) {
        return displayNameOf(userId);
    }
}