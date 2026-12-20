package org.davidbohl.dirigent.deployments.updates.pull;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.UUID;

import org.davidbohl.dirigent.deployments.updates.persistence.DeploymentUpdateRepository;
import org.davidbohl.dirigent.deployments.updates.persistence.entity.DeploymentUpdateEntity.Status;
import org.davidbohl.dirigent.deployments.updates.event.DeploymentUpdateApplyRequestedEvent;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

class DeploymentUpdatePullCompletionServiceTest {
    private final DeploymentUpdateRepository repository = mock(DeploymentUpdateRepository.class);
    private final ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
    private final DeploymentUpdatePullCompletionService service = new DeploymentUpdatePullCompletionService(repository, publisher);

    @Test
    void appliesQueuedUpdateOnlyAfterSuccessfulPull() {
        UUID id = UUID.randomUUID();
        when(repository.transition(eq(id), eq(Status.APPLY_QUEUED), eq(Status.RUNNING), eq(true),
                eq("Applying image update"), any())).thenReturn(1);

        service.finish(id, true, "Image downloaded");

        verify(publisher).publishEvent(any(DeploymentUpdateApplyRequestedEvent.class));
    }

    @Test
    void retainsFailedPullWithoutApplyingQueuedUpdate() {
        UUID id = UUID.randomUUID();
        when(repository.transition(eq(id), eq(Status.APPLY_QUEUED), eq(Status.PULL_FAILED), eq(false),
                eq("Pull failed"), any())).thenReturn(1);

        service.finish(id, false, "Pull failed");

        verify(repository).transition(eq(id), eq(Status.APPLY_QUEUED), eq(Status.PULL_FAILED), eq(false),
                eq("Pull failed"), any());
        verify(publisher, never()).publishEvent(any(DeploymentUpdateApplyRequestedEvent.class));
    }
}