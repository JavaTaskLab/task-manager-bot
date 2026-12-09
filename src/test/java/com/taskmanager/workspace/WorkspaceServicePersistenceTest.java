package com.taskmanager.workspace;

import com.taskmanager.model.Role;
import com.taskmanager.model.Workspace;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class WorkspaceServicePersistenceTest {
    @Test
    void persistsSpacesMembersRolesAndRemovedMembers(@TempDir Path tempDir) {
        Path file = tempDir.resolve("workspaces.json");
        WorkspaceService firstRun = new WorkspaceService(file);
        Workspace workspace = firstRun.getOrCreate(2_000_000_001L, 100L, true);
        firstRun.ensureMember(workspace, 200L);
        firstRun.setRole(workspace.id(), 100L, 200L, Role.OBSERVER);
        firstRun.removeMember(workspace.id(), 100L, 200L);

        WorkspaceService afterRestart = new WorkspaceService(file);
        Workspace restored = afterRestart.findByPeerId(2_000_000_001L);
        assertNotNull(restored);
        assertEquals(workspace.id(), restored.id());
        assertEquals(Role.MANAGER, afterRestart.member(restored.id(), 100L).role());
        assertNull(afterRestart.member(restored.id(), 200L));
        assertNull(afterRestart.ensureMember(restored, 200L), "удалённый участник не должен вернуться автоматически");

        afterRestart.addMember(restored.id(), 100L, 200L, Role.EXECUTOR);
        assertEquals(Role.EXECUTOR, afterRestart.member(restored.id(), 200L).role());
    }
}
