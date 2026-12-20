package org.davidbohl.dirigent.deployments.updates.apply;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.UUID;

import org.davidbohl.dirigent.deployments.management.DeploymentsService;
import org.davidbohl.dirigent.deployments.notification.NotificationService;
import org.davidbohl.dirigent.deployments.updates.persistence.DeploymentUpdateRepository;
import org.davidbohl.dirigent.deployments.updates.persistence.entity.DeploymentUpdateEntity;
import org.davidbohl.dirigent.deployments.updates.event.DeploymentUpdateApplyRequestedEvent;
import org.davidbohl.dirigent.deployments.updates.registry.DockerRegistryAuthService;
import org.davidbohl.dirigent.utility.process.ProcessResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

class DeploymentUpdateApplyServiceTest {

    private final DeploymentUpdateRepository repository = mock(DeploymentUpdateRepository.class);
    private final DeploymentsService deploymentsService = mock(DeploymentsService.class);
    private final DockerRegistryAuthService registryAuthService = mock(DockerRegistryAuthService.class);
    private final NotificationService notificationService = mock(NotificationService.class);
    private final DeploymentUpdateApplyService service = new DeploymentUpdateApplyService(
            repository, deploymentsService, registryAuthService, notificationService);

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "composeCommand", "docker compose");
    }

    @Test
    void retainsSuccessfulComposeOutcome() {
        DeploymentUpdateEntity update = runningUpdate();
        when(repository.findById(update.getId())).thenReturn(Optional.of(update));
        when(deploymentsService.runCommandForDeployment(eq("api"), any()))
                .thenReturn(new ProcessResult(0, "", ""));

        service.apply(update.getId());

        assertEquals(DeploymentUpdateEntity.Status.SUCCEEDED, update.getStatus());
        assertEquals("Image update applied", update.getMessage());
        assertFalse(update.isRunning());
        verify(repository).delete(update);
        org.mockito.Mockito.verify(repository, org.mockito.Mockito.never()).save(update);
        verify(notificationService).sendNotice("Image update applied: api/web", "example.test/app:latest");
    }

    @Test
    void applyWorkerRunsOnlyAfterTheRequestTransactionCommits() throws Exception {
        var listener = DeploymentUpdateApplyService.class.getMethod("apply", DeploymentUpdateApplyRequestedEvent.class);

        assertEquals(TransactionPhase.AFTER_COMMIT,
                listener.getAnnotation(TransactionalEventListener.class).phase());
    }

    @Test
    void deletesSuccessfulUpdatesFromPersistence() {
        DeploymentUpdateEntity update = runningUpdate();
        when(repository.findById(update.getId())).thenReturn(Optional.of(update));
        when(deploymentsService.runCommandForDeployment(eq("api"), any()))
                .thenReturn(new ProcessResult(0, "", ""));

        service.apply(update.getId());

        verify(repository).delete(update);
    }

    @Test
    void retainsFailureWhenComposeReturnsNonzeroWithoutExposingOutput() {
        DeploymentUpdateEntity update = runningUpdate();
        when(repository.findById(update.getId())).thenReturn(Optional.of(update));
        when(deploymentsService.runCommandForDeployment(eq("api"), any()))
                .thenReturn(new ProcessResult(7, "", "sensitive command output"));

        service.apply(update.getId());

        assertEquals(DeploymentUpdateEntity.Status.FAILED, update.getStatus());
        assertEquals("Compose update failed (exit code 7)", update.getMessage());
        assertFalse(update.isRunning());
        verify(repository).save(update);
    }

    private static DeploymentUpdateEntity runningUpdate() {
        DeploymentUpdateEntity update = new DeploymentUpdateEntity();
        update.setId(UUID.randomUUID());
        update.setDeploymentName("api");
        update.setService("web");
        update.setImage("example.test/app:latest");
        update.setRunning(true);
        update.setStatus(DeploymentUpdateEntity.Status.RUNNING);
        return update;
    }
}