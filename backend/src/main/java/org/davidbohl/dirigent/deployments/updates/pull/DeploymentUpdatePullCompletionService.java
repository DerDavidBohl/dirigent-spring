package org.davidbohl.dirigent.deployments.updates.pull;

import java.time.Instant;
import java.util.UUID;

import org.davidbohl.dirigent.deployments.updates.persistence.DeploymentUpdateRepository;
import org.davidbohl.dirigent.deployments.updates.persistence.entity.DeploymentUpdateEntity.Status;
import org.davidbohl.dirigent.deployments.updates.event.DeploymentUpdateApplyRequestedEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DeploymentUpdatePullCompletionService {
    private final DeploymentUpdateRepository repository;
    private final ApplicationEventPublisher eventPublisher;

    public DeploymentUpdatePullCompletionService(DeploymentUpdateRepository repository,
            ApplicationEventPublisher eventPublisher) {
        this.repository = repository;
        this.eventPublisher = eventPublisher;
    }

    @Transactional
    public void finish(UUID id, boolean success, String message) {
        Status finished = success ? Status.PULLED : Status.PULL_FAILED;
        if (repository.transition(id, Status.PULLING, finished, false, message, Instant.now()) != 0) {
            return;
        }
        Status queuedResult = success ? Status.RUNNING : Status.PULL_FAILED;
        String queuedMessage = success ? "Applying image update" : message;
        if (repository.transition(id, Status.APPLY_QUEUED, queuedResult, success, queuedMessage, Instant.now()) != 0
                && success) {
            eventPublisher.publishEvent(new DeploymentUpdateApplyRequestedEvent(this, id));
        }
    }
}