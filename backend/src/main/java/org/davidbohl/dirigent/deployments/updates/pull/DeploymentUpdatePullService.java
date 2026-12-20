package org.davidbohl.dirigent.deployments.updates.pull;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import org.davidbohl.dirigent.deployments.management.DeploymentsService;
import org.davidbohl.dirigent.deployments.notification.NotificationService;
import org.davidbohl.dirigent.deployments.updates.persistence.DeploymentUpdateRepository;
import org.davidbohl.dirigent.deployments.updates.persistence.entity.DeploymentUpdateEntity;
import org.davidbohl.dirigent.deployments.updates.event.DeploymentUpdatePullRequestedEvent;
import org.davidbohl.dirigent.deployments.updates.registry.DockerRegistryAuthService;
import org.springframework.context.event.EventListener;
import org.davidbohl.dirigent.utility.process.ProcessResult;
import org.davidbohl.dirigent.utility.process.ComposeCommand;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import lombok.extern.slf4j.Slf4j;

@Service
@Slf4j
public class DeploymentUpdatePullService {

    private final DeploymentUpdateRepository repository;
    private final DeploymentsService deploymentsService;
    private final DockerRegistryAuthService registryAuthService;
    private final NotificationService notificationService;
    private final DeploymentUpdatePullCompletionService completionService;
    @Value("${dirigent.compose.command:docker compose}")
    private String composeCommand = "docker compose";
    @Value("${dirigent.updates.pull-timeout-seconds:900}")
    private long pullTimeoutSeconds = 900;

    public DeploymentUpdatePullService(DeploymentUpdateRepository repository, DeploymentsService deploymentsService,
            DockerRegistryAuthService registryAuthService, NotificationService notificationService,
            DeploymentUpdatePullCompletionService completionService) {
        this.repository = repository;
        this.deploymentsService = deploymentsService;
        this.registryAuthService = registryAuthService;
        this.notificationService = notificationService;
        this.completionService = completionService;
    }

    @Async
    @EventListener
    public void pull(DeploymentUpdatePullRequestedEvent event) {
        pull(event.updateId());
    }

    void pull(UUID id) {
        DeploymentUpdateEntity update = repository.findById(id).orElse(null);
        if (update == null || (update.getStatus() != DeploymentUpdateEntity.Status.PULLING
            && update.getStatus() != DeploymentUpdateEntity.Status.APPLY_QUEUED) || !update.isRunning()) {
            return;
        }
        try {
            if (pullTimeoutSeconds <= 0) {
                throw new IllegalArgumentException("Image pull timeout must be positive");
            }
            long timeoutMs = TimeUnit.SECONDS.toMillis(pullTimeoutSeconds);
            long start = System.nanoTime();
            registryAuthService.loginToConfiguredRegistries(timeoutMs);
            long remainingMs = timeoutMs - TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
            if (remainingMs <= 0) {
                throw new ImagePullTimeoutException();
            }
            List<String> command = ComposeCommand.split(composeCommand);
            command.addAll(List.of("pull", update.getService()));
            ProcessResult result = deploymentsService.runCommandForDeployment(update.getDeploymentName(), command, remainingMs);
            if (result.timedOut()) {
                throw new ImagePullTimeoutException();
            } else if (result.exitCode() == 0) {
                finish(update, DeploymentUpdateEntity.Status.PULLED, "Image downloaded; apply when ready");
            } else {
                finish(update, DeploymentUpdateEntity.Status.PULL_FAILED,
                        "Image pull failed (exit code " + result.exitCode() + "); it will be retried on a later scan");
                log.warn("Automatic image pull failed for deployment {} service {} with exit code {}",
                        update.getDeploymentName(), update.getService(), result.exitCode());
            }
        } catch (ImagePullTimeoutException exception) {
            finish(update, DeploymentUpdateEntity.Status.PULL_FAILED,
                "Image pull timed out; it will be retried on a later scan");
            log.warn("Automatic image pull timed out for deployment {} service {}",
                update.getDeploymentName(), update.getService());
        } catch (RuntimeException exception) {
            finish(update, DeploymentUpdateEntity.Status.PULL_FAILED,
                    "Image pull failed due to a process error; it will be retried on a later scan");
            log.warn("Automatic image pull failed for deployment {} service {}",
                    update.getDeploymentName(), update.getService());
        }
    }

    private void finish(DeploymentUpdateEntity update, DeploymentUpdateEntity.Status status, String message) {
        completionService.finish(update.getId(), status == DeploymentUpdateEntity.Status.PULLED, message);
        if (status == DeploymentUpdateEntity.Status.PULL_FAILED) {
            notificationService.sendNotice("Image pull failed: " + update.getDeploymentName() + "/" + update.getService(),
                    message);
        }
    }
}