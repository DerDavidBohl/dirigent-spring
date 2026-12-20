package org.davidbohl.dirigent.deployments.updates.pull;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.davidbohl.dirigent.deployments.management.DeploymentsService;
import org.davidbohl.dirigent.deployments.notification.NotificationService;
import org.davidbohl.dirigent.deployments.updates.persistence.DeploymentUpdateRepository;
import org.davidbohl.dirigent.deployments.updates.persistence.entity.DeploymentUpdateEntity;
import org.davidbohl.dirigent.deployments.updates.registry.DockerRegistryAuthService;
import org.davidbohl.dirigent.utility.process.ProcessResult;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class DeploymentUpdatePullServiceTest {

    private final DeploymentUpdateRepository repository = mock(DeploymentUpdateRepository.class);
    private final DeploymentsService deploymentsService = mock(DeploymentsService.class);
    private final DockerRegistryAuthService registryAuthService = mock(DockerRegistryAuthService.class);
    private final NotificationService notificationService = mock(NotificationService.class);
        private final DeploymentUpdatePullCompletionService completionService = mock(DeploymentUpdatePullCompletionService.class);
    private final DeploymentUpdatePullService service = new DeploymentUpdatePullService(
            repository, deploymentsService, registryAuthService, notificationService, completionService);

    @org.junit.jupiter.api.BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "composeCommand", "docker compose");
    }

    @Test
    void pullsOnlyTheSelectedServiceAndRetainsPulledStatus() throws Exception {
        DeploymentUpdateEntity update = pullingUpdate();
        when(repository.findById(update.getId())).thenReturn(Optional.of(update));
        when(deploymentsService.runCommandForDeployment(eq("api"), any(), org.mockito.ArgumentMatchers.anyLong()))
                .thenReturn(new ProcessResult(0, "", ""));

        service.pull(update.getId());

        verify(deploymentsService).runCommandForDeployment(eq("api"),
            eq(List.of("docker", "compose", "pull", "web")), org.mockito.ArgumentMatchers.longThat(value -> value > 0 && value <= 900_000));
        verify(completionService).finish(update.getId(), true, "Image downloaded; apply when ready");
        verify(registryAuthService).loginToConfiguredRegistries(900_000);
    }

    @Test
    void retainsRetryableFailureWithoutExposingProcessOutput() throws Exception {
        DeploymentUpdateEntity update = pullingUpdate();
        when(repository.findById(update.getId())).thenReturn(Optional.of(update));
        when(deploymentsService.runCommandForDeployment(eq("api"), any(), org.mockito.ArgumentMatchers.anyLong()))
                .thenReturn(new ProcessResult(4, "", "private registry detail"));

        service.pull(update.getId());

        String message = "Image pull failed (exit code 4); it will be retried on a later scan";
        verify(completionService).finish(update.getId(), false, message);
        verify(notificationService).sendNotice("Image pull failed: api/web", message);
    }

        @Test
        void reportsTimedOutPullAsRetryableFailure() {
        DeploymentUpdateEntity update = pullingUpdate();
        update.setStatus(DeploymentUpdateEntity.Status.APPLY_QUEUED);
        when(repository.findById(update.getId())).thenReturn(Optional.of(update));
        when(deploymentsService.runCommandForDeployment(eq("api"), any(), org.mockito.ArgumentMatchers.anyLong()))
            .thenReturn(new ProcessResult(137, "", "private detail", true));

        service.pull(update.getId());

        verify(completionService).finish(update.getId(), false,
            "Image pull timed out; it will be retried on a later scan");
        }

        @Test
        void reportsRegistryLoginTimeoutWithoutStartingPull() {
        DeploymentUpdateEntity update = pullingUpdate();
        when(repository.findById(update.getId())).thenReturn(Optional.of(update));
        org.mockito.Mockito.doThrow(new ImagePullTimeoutException()).when(registryAuthService)
            .loginToConfiguredRegistries(org.mockito.ArgumentMatchers.anyLong());

        service.pull(update.getId());

        verify(completionService).finish(update.getId(), false,
            "Image pull timed out; it will be retried on a later scan");
        verify(deploymentsService, org.mockito.Mockito.never())
            .runCommandForDeployment(any(), any(), org.mockito.ArgumentMatchers.anyLong());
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