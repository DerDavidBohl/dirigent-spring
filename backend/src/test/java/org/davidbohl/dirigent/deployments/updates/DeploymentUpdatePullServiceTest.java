package org.davidbohl.dirigent.deployments.updates;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.File;
import java.util.Optional;
import java.util.UUID;

import org.davidbohl.dirigent.deployments.management.DeploymentsService;
import org.davidbohl.dirigent.deployments.notification.NotificationService;
import org.davidbohl.dirigent.deployments.updates.entity.DeploymentUpdateEntity;
import org.davidbohl.dirigent.utility.process.ProcessResult;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class DeploymentUpdatePullServiceTest {

    private final DeploymentUpdateRepository repository = mock(DeploymentUpdateRepository.class);
    private final DeploymentsService deploymentsService = mock(DeploymentsService.class);
    private final DockerRegistryAuthService registryAuthService = mock(DockerRegistryAuthService.class);
    private final NotificationService notificationService = mock(NotificationService.class);
    private final DeploymentUpdatePullService service = new DeploymentUpdatePullService(
            repository, deploymentsService, registryAuthService, notificationService);

    @org.junit.jupiter.api.BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "composeCommand", "docker compose");
    }

    @Test
    void pullsOnlyTheSelectedServiceAndRetainsPulledStatus() throws Exception {
        DeploymentUpdateEntity update = pullingUpdate();
        when(repository.findById(update.getId())).thenReturn(Optional.of(update));
        when(deploymentsService.runCommandForDeployment(eq("api"), any()))
                .thenReturn(new ProcessResult(0, "", ""));

        service.pull(update.getId());

        var command = org.mockito.ArgumentCaptor.forClass(java.util.List.class);
        verify(deploymentsService).runCommandForDeployment(eq("api"), command.capture());
        assertEquals(java.util.List.of("docker", "compose", "pull", "web"), command.getValue());
        assertEquals(DeploymentUpdateEntity.Status.PULLED, update.getStatus());
        assertEquals("Image downloaded; apply when ready", update.getMessage());
        assertFalse(update.isRunning());
        verify(registryAuthService).loginToConfiguredRegistries();
    }

    @Test
    void retainsRetryableFailureWithoutExposingProcessOutput() throws Exception {
        DeploymentUpdateEntity update = pullingUpdate();
        when(repository.findById(update.getId())).thenReturn(Optional.of(update));
        when(deploymentsService.runCommandForDeployment(eq("api"), any()))
                .thenReturn(new ProcessResult(4, "", "private registry detail"));

        service.pull(update.getId());

        assertEquals(DeploymentUpdateEntity.Status.PULL_FAILED, update.getStatus());
        assertEquals("Image pull failed (exit code 4); it will be retried on a later scan", update.getMessage());
        assertFalse(update.isRunning());
        verify(notificationService).sendNotice("Image pull failed: api/web", update.getMessage());
    }

    private static DeploymentUpdateEntity pullingUpdate() {
        DeploymentUpdateEntity update = new DeploymentUpdateEntity();
        update.setId(UUID.randomUUID());
        update.setDeploymentName("api");
        update.setService("web");
        update.setImage("example.test/app:latest");
        update.setRunning(true);
        update.setStatus(DeploymentUpdateEntity.Status.PULLING);
        return update;
    }
}