package org.davidbohl.dirigent.deployments.updates;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import org.davidbohl.dirigent.deployments.config.DeploymentsConfigurationProvider;
import org.davidbohl.dirigent.deployments.config.model.Deployment;
import org.davidbohl.dirigent.deployments.notification.NotificationService;
import org.davidbohl.dirigent.deployments.updates.dto.DeploymentUpdateDto;
import org.davidbohl.dirigent.deployments.updates.entity.DeploymentUpdateEntity;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.ContextRefreshedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import lombok.extern.slf4j.Slf4j;

@Service
@Slf4j
public class DeploymentUpdateService {

    private final DeploymentUpdateRepository repository;
    private final DockerImageUpdateDiscovery discovery;
    private final DeploymentsConfigurationProvider configurationProvider;
    private final DeploymentUpdateApplyService applyService;
    private final NotificationService notificationService;

    @Value("${dirigent.updates.disabled:false}")
    private boolean updatesDisabled;

    public DeploymentUpdateService(DeploymentUpdateRepository repository, DockerImageUpdateDiscovery discovery,
            DeploymentsConfigurationProvider configurationProvider, DeploymentUpdateApplyService applyService,
            NotificationService notificationService) {
        this.repository = repository;
        this.discovery = discovery;
        this.configurationProvider = configurationProvider;
        this.applyService = applyService;
        this.notificationService = notificationService;
    }

    @Async
    @Scheduled(fixedRateString = "${dirigent.update.rate:3}", timeUnit = TimeUnit.HOURS)
    public void runScheduledScan() {
        requestScan();
    }

    @Async
    public void requestScan() {
        if (updatesDisabled) {
            return;
        }
        List<Deployment> deployments;
        try {
            deployments = configurationProvider.getConfiguration().deployments();
        } catch (RuntimeException exception) {
            log.warn("Could not load deployment configuration for image update discovery");
            return;
        }
        for (Deployment deployment : deployments) {
            scanDeployment(deployment);
        }
    }

    @Transactional(readOnly = true)
    public List<DeploymentUpdateDto> getDeploymentUpdates() {
        return repository.findAll().stream().map(DeploymentUpdateService::toDto).toList();
    }

    @Transactional
    public void runDeploymentUpdate(DeploymentUpdateDto request) {
        if (request == null || request.deploymentName() == null || request.service() == null || request.image() == null) {
            throw new IllegalArgumentException("An update selection is required");
        }
        DeploymentUpdateEntity update = repository.findAllByDeploymentNameAndServiceAndImage(
                        request.deploymentName(), request.service(), request.image()).stream()
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("The selected image update is no longer available"));
        if (update.isRunning()) {
            throw new IllegalArgumentException("The selected image update is already running");
        }
        update.setRunning(true);
        update.setStatus(DeploymentUpdateEntity.Status.RUNNING);
        update.setMessage("Applying image update");
        update.setUpdatedAt(Instant.now());
        repository.save(update);
        applyService.apply(update.getId());
    }

    @EventListener(ContextRefreshedEvent.class)
    @Transactional
    public void markInterruptedUpdatesFailed() {
        for (DeploymentUpdateEntity update : repository.findAll()) {
            if (update.isRunning()) {
                update.setRunning(false);
                update.setStatus(DeploymentUpdateEntity.Status.FAILED);
                update.setMessage("Image update was interrupted by a server restart");
                update.setUpdatedAt(Instant.now());
                repository.save(update);
            }
        }
    }

    private void scanDeployment(Deployment deployment) {
        DockerImageUpdateDiscovery.ScanResult result = discovery.scan(deployment);
        Set<String> currentCandidates = new HashSet<>();
        for (DockerImageUpdateDiscovery.Candidate candidate : result.updates()) {
            String key = key(candidate.service(), candidate.image());
            currentCandidates.add(key);
            List<DeploymentUpdateEntity> existing = repository.findAllByDeploymentNameAndServiceAndImage(
                    candidate.deploymentName(), candidate.service(), candidate.image());
            if (existing.isEmpty()) {
                DeploymentUpdateEntity update = new DeploymentUpdateEntity();
                update.setDeploymentName(candidate.deploymentName());
                update.setService(candidate.service());
                update.setImage(candidate.image());
                update.setStatus(DeploymentUpdateEntity.Status.DISCOVERED);
                update.setMessage("A newer image is available");
                update.setUpdatedAt(Instant.now());
                repository.save(update);
                log.info("Image update discovered for deployment {} service {}", candidate.deploymentName(), candidate.service());
                notificationService.sendNotice(
                    "Image update available: " + candidate.deploymentName() + "/" + candidate.service(),
                    candidate.image());
            } else {
                for (DeploymentUpdateEntity update : existing) {
                    if (update.getStatus() == DeploymentUpdateEntity.Status.SUCCEEDED) {
                        update.setStatus(DeploymentUpdateEntity.Status.DISCOVERED);
                        update.setMessage("A newer image is still available");
                        update.setUpdatedAt(Instant.now());
                        repository.save(update);
                    }
                }
            }
        }
        if (result.complete()) {
            for (DeploymentUpdateEntity update : repository.findAllByDeploymentName(deployment.name())) {
                if (!update.isRunning() && !currentCandidates.contains(key(update.getService(), update.getImage()))) {
                    repository.delete(update);
                }
            }
        }
    }

    private static String key(String service, String image) {
        return service + "\n" + image;
    }

    private static DeploymentUpdateDto toDto(DeploymentUpdateEntity update) {
        return new DeploymentUpdateDto(update.getDeploymentName(), update.getService(), update.getImage(),
                update.isRunning(), update.getStatus() == null ? "DISCOVERED" : update.getStatus().name(),
                update.getMessage());
    }
}