package org.davidbohl.dirigent.deployments.updates;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import org.davidbohl.dirigent.deployments.management.DeploymentsService;
import org.davidbohl.dirigent.deployments.notification.NotificationService;
import org.davidbohl.dirigent.deployments.updates.entity.DeploymentUpdateEntity;
import org.davidbohl.dirigent.deployments.updates.event.DeploymentUpdatePullRequestedEvent;
import org.springframework.context.event.EventListener;
import org.davidbohl.dirigent.utility.process.ProcessResult;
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
    @Value("${dirigent.compose.command:docker compose}")
    private String composeCommand = "docker compose";

    public DeploymentUpdatePullService(DeploymentUpdateRepository repository, DeploymentsService deploymentsService,
            DockerRegistryAuthService registryAuthService, NotificationService notificationService) {
        this.repository = repository;
        this.deploymentsService = deploymentsService;
        this.registryAuthService = registryAuthService;
        this.notificationService = notificationService;
    }

    @Async
    @EventListener
    public void pull(DeploymentUpdatePullRequestedEvent event) {
        pull(event.updateId());
    }

    void pull(UUID id) {
        DeploymentUpdateEntity update = repository.findById(id).orElse(null);
        if (update == null || update.getStatus() != DeploymentUpdateEntity.Status.PULLING || !update.isRunning()) {
            return;
        }
        try {
            registryAuthService.loginToConfiguredRegistries();
            List<String> command = new ArrayList<>(Arrays.asList(composeCommand.trim().split("\\s+")));
            command.addAll(List.of("pull", update.getService()));
            ProcessResult result = deploymentsService.runCommandForDeployment(update.getDeploymentName(), command);
            if (result.exitCode() == 0) {
                finish(update, DeploymentUpdateEntity.Status.PULLED, "Image downloaded; apply when ready");
            } else {
                finish(update, DeploymentUpdateEntity.Status.PULL_FAILED,
                        "Image pull failed (exit code " + result.exitCode() + "); it will be retried on a later scan");
                log.warn("Automatic image pull failed for deployment {} service {} with exit code {}",
                        update.getDeploymentName(), update.getService(), result.exitCode());
            }
        } catch (RuntimeException exception) {
            finish(update, DeploymentUpdateEntity.Status.PULL_FAILED,
                    "Image pull failed due to a process error; it will be retried on a later scan");
            log.warn("Automatic image pull failed for deployment {} service {}",
                    update.getDeploymentName(), update.getService());
        }
    }

    private void finish(DeploymentUpdateEntity update, DeploymentUpdateEntity.Status status, String message) {
        update.setRunning(false);
        update.setStatus(status);
        update.setMessage(message);
        update.setUpdatedAt(Instant.now());
        repository.save(update);
        if (status == DeploymentUpdateEntity.Status.PULL_FAILED) {
            notificationService.sendNotice("Image pull failed: " + update.getDeploymentName() + "/" + update.getService(),
                    message);
        }
    }
}