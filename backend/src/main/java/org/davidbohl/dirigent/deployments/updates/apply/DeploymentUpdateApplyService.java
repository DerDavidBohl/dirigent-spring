package org.davidbohl.dirigent.deployments.updates.apply;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.davidbohl.dirigent.deployments.management.DeploymentsService;
import org.davidbohl.dirigent.deployments.notification.NotificationService;
import org.davidbohl.dirigent.deployments.updates.persistence.DeploymentUpdateRepository;
import org.davidbohl.dirigent.deployments.updates.persistence.entity.DeploymentUpdateEntity;
import org.davidbohl.dirigent.deployments.updates.event.DeploymentUpdateApplyRequestedEvent;
import org.davidbohl.dirigent.deployments.updates.registry.DockerRegistryAuthService;
import org.davidbohl.dirigent.utility.process.ComposeCommand;
import org.davidbohl.dirigent.utility.process.ProcessResult;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.annotation.Transactional;

import lombok.extern.slf4j.Slf4j;

@Service
@Slf4j
public class DeploymentUpdateApplyService {

    private final DeploymentUpdateRepository repository;
    private final DeploymentsService deploymentsService;
    private final DockerRegistryAuthService registryAuthService;
    private final NotificationService notificationService;

    @Value("${dirigent.compose.command}")
    private String composeCommand;

    public DeploymentUpdateApplyService(DeploymentUpdateRepository repository, DeploymentsService deploymentsService,
            DockerRegistryAuthService registryAuthService, NotificationService notificationService) {
        this.repository = repository;
        this.deploymentsService = deploymentsService;
        this.registryAuthService = registryAuthService;
        this.notificationService = notificationService;
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void apply(DeploymentUpdateApplyRequestedEvent event) {
        apply(event.updateId());
    }

    void apply(UUID id) {
        DeploymentUpdateEntity update = repository.findById(id).orElse(null);
        if (update == null || !update.isRunning()) {
            return;
        }
        try {
            registryAuthService.loginToConfiguredRegistries();
            List<String> command = ComposeCommand.split(composeCommand);
            command.addAll(List.of("up", "--pull", "always", "--force-recreate", "--remove-orphans", "-d",
                    update.getService()));
            ProcessResult result = deploymentsService.runCommandForDeployment(update.getDeploymentName(), command);
            if (result.exitCode() == 0) {
                finish(update, DeploymentUpdateEntity.Status.SUCCEEDED, "Image update applied");
                notificationService.sendNotice("Image update applied: " + update.getDeploymentName() + "/" + update.getService(),
                        update.getImage());
            } else {
                String message = "Compose update failed (exit code " + result.exitCode() + ")";
                finish(update, DeploymentUpdateEntity.Status.FAILED, message);
                notificationService.sendNotice("Image update failed: " + update.getDeploymentName() + "/" + update.getService(),
                        message);
            }
        } catch (RuntimeException exception) {
            log.warn("Image update failed for deployment {} service {}", update.getDeploymentName(), update.getService());
            String message = "Image update failed due to a process error";
            finish(update, DeploymentUpdateEntity.Status.FAILED, message);
            notificationService.sendNotice("Image update failed: " + update.getDeploymentName() + "/" + update.getService(),
                    message);
        }
    }

    @Transactional
    void finish(DeploymentUpdateEntity update, DeploymentUpdateEntity.Status status, String message) {
        update.setRunning(false);
        update.setStatus(status);
        update.setMessage(message);
        update.setUpdatedAt(Instant.now());
        if (status == DeploymentUpdateEntity.Status.SUCCEEDED) {
            repository.delete(update);
        } else {
            repository.save(update);
        }
    }
}