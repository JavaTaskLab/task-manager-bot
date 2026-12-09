package com.taskmanager.workspace;

import com.taskmanager.model.Role;
import com.taskmanager.model.Workspace;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WorkspaceDisplayNameTest {
    @Test
    void managerCanRenameMemberAndMemberCanRenameSelfWithinWorkspace() {
        WorkspaceService service = new WorkspaceService();
        Workspace workspace = service.getOrCreate(2_000_000_777L, 101L, true);
        service.ensureMember(workspace, 101L);
        service.ensureMember(workspace, 202L);

        var renamedByManager = service.renameMember(workspace.id(), 101L, 202L, "Алексей");
        assertEquals("Алексей", renamedByManager.displayName());
        assertEquals(Role.EXECUTOR, renamedByManager.role());

        var renamedSelf = service.renameMember(workspace.id(), 202L, 202L, "Лёша");
        assertEquals("Лёша", renamedSelf.displayName());
        assertEquals("Лёша", service.member(workspace.id(), 202L).effectiveDisplayName("user_202"));
    }

    @Test
    void executorCannotRenameAnotherMemberAndNamesAreValidated() {
        WorkspaceService service = new WorkspaceService();
        Workspace workspace = service.getOrCreate(2_000_000_778L, 101L, true);
        service.ensureMember(workspace, 101L);
        service.ensureMember(workspace, 202L);

        assertThrows(IllegalArgumentException.class,
                () -> service.renameMember(workspace.id(), 202L, 101L, "Owner renamed"));
        assertThrows(IllegalArgumentException.class,
                () -> service.renameMember(workspace.id(), 202L, 202L, "  "));
        assertThrows(IllegalArgumentException.class,
                () -> service.renameMember(workspace.id(), 202L, 202L, "x".repeat(81)));
    }
}
