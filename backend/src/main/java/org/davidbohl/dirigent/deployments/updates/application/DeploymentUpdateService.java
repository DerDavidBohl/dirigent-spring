package org.davidbohl.dirigent.deployments.updates.application;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.TimeUnit;

import org.davidbohl.dirigent.deployments.config.DeploymentsConfigurationProvider;
import org.davidbohl.dirigent.deployments.config.model.Deployment;
import org.davidbohl.dirigent.deployments.notification.NotificationService;
import org.davidbohl.dirigent.deployments.updates.api.dto.DeploymentUpdateDto;
import org.davidbohl.dirigent.deployments.updates.api.dto.DeploymentUpdateCheckStatus;
import org.davidbohl.dirigent.deployments.updates.discovery.DockerImageUpdateDiscovery;
import org.davidbohl.dirigent.deployments.updates.persistence.DeploymentUpdateRepository;
import org.davidbohl.dirigent.deployments.updates.persistence.entity.DeploymentUpdateEntity;
import org.davidbohl.dirigent.deployments.updates.event.DeploymentUpdateApplyRequestedEvent;
import org.davidbohl.dirigent.deployments.updates.event.DeploymentUpdatePullRequestedEvent;
import org.davidbohl.dirigent.deployments.updates.event.DeploymentUpdateScanRequestedEvent;
import org.springframework.context.ApplicationEventPublisher;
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
    private final NotificationService notificationService;
    private final ApplicationEventPublisher eventPublisher;
    private final AtomicBoolean scanRunning = new AtomicBoolean();

    @Value("${dirigent.updates.disabled:false}")
    private boolean updatesDisabled;

    @Value("${dirigent.updates.auto-pull:true}")
    private boolean autoPullEnabled = true;

    public DeploymentUpdateService(DeploymentUpdateRepository repository, DockerImageUpdateDiscovery discovery,
            DeploymentsConfigurationProvider configurationProvider,
            NotificationService notificationService, ApplicationEventPublisher eventPublisher) {
        this.repository = repository;
        this.discovery = discovery;
        this.configurationProvider = configurationProvider;
        this.notificationService = notificationService;
        this.eventPublisher = eventPublisher;
    }

    @Scheduled(fixedRateString = "${dirigent.update.rate:3}", timeUnit = TimeUnit.HOURS)
    public void runScheduledScan() {
        requestScan();
    }

    public boolean requestScan() {
        if (updatesDisabled) {
            return false;
        }
        if (!scanRunning.compareAndSet(false, true)) {
            return true;
        }
        try {
            eventPublisher.publishEvent(new DeploymentUpdateScanRequestedEvent(this));
        } catch (RuntimeException exception) {
            scanRunning.set(false);
            throw exception;
        }
        return true;
    }

    public DeploymentUpdateCheckStatus getCheckStatus() {
        return new DeploymentUpdateCheckStatus(scanRunning.get());
    }

    @Async
    @EventListener
    public void scanRequested(DeploymentUpdateScanRequestedEvent event) {
        try {
            scanConfiguredDeployments();
        } finally {
            scanRunning.set(false);
        }
    }

    private void scanConfiguredDeployments() {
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
        if (repository.transitionSelection(request.deploymentName(), request.service(), request.image(),
                DeploymentUpdateEntity.Status.PULLING, DeploymentUpdateEntity.Status.APPLY_QUEUED,
                "Update queued until image download completes", Instant.now()) > 0) {
            return;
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
        eventPublisher.publishEvent(new DeploymentUpdateApplyRequestedEvent(this, update.getId()));
    }

    @EventListener(ContextRefreshedEvent.class)
    @Transactional
    public void markInterruptedUpdatesFailed() {
        repository.deleteAllByStatus(DeploymentUpdateEntity.Status.SUCCEEDED);
        for (DeploymentUpdateEntity update : repository.findAll()) {
            if (update.isRunning()) {
                update.setRunning(false);
                boolean pullWasInterrupted = update.getStatus() == DeploymentUpdateEntity.Status.PULLING
                    || update.getStatus() == DeploymentUpdateEntity.Status.APPLY_QUEUED;
                update.setStatus(pullWasInterrupted
                    ? DeploymentUpdateEntity.Status.PULL_FAILED
                    : DeploymentUpdateEntity.Status.FAILED);
                update.setMessage(pullWasInterrupted
                    ? "Image pull was interrupted; it will be retried on a later scan"
                    : "Image update was interrupted by a server restart");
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
            List<DeploymentUpdateEntity> updates = repository.findAllByDeploymentNameAndServiceAndImage(
                    candidate.deploymentName(), candidate.service(), candidate.image());
                if (!updates.isEmpty() && updates.stream()
                    .allMatch(update -> update.getStatus() == DeploymentUpdateEntity.Status.SUCCEEDED)) {
                repository.deleteAll(updates);
                updates = List.of();
                }
            if (updates.isEmpty()) {
                DeploymentUpdateEntity update = new DeploymentUpdateEntity();
                update.setDeploymentName(candidate.deploymentName());
                update.setService(candidate.service());
                update.setImage(candidate.image());
                update.setDigest(candidate.digest());
                update.setVersion(candidate.version());
                update.setStatus(DeploymentUpdateEntity.Status.DISCOVERED);
                update.setMessage("A newer image is available");
                update.setUpdatedAt(Instant.now());
                DeploymentUpdateEntity saved = repository.save(update);
                updates = List.of(saved == null ? update : saved);
                log.info("Image update discovered for deployment {} service {}", candidate.deploymentName(), candidate.service());
                notificationService.sendNotice(
                    "Image update available: " + candidate.deploymentName() + "/" + candidate.service(),
                    candidate.image());
            }
            for (DeploymentUpdateEntity update : updates) {
                if (!update.isRunning() && (!java.util.Objects.equals(update.getDigest(), candidate.digest())
                        || !java.util.Objects.equals(update.getVersion(), candidate.version()))) {
                    if (update.getStatus() == DeploymentUpdateEntity.Status.PULLED
                            && !java.util.Objects.equals(update.getDigest(), candidate.digest())) {
                        update.setStatus(DeploymentUpdateEntity.Status.DISCOVERED);
                        update.setMessage("A newer image is available");
                    }
                    update.setDigest(candidate.digest());
                    update.setVersion(candidate.version());
                    repository.save(update);
                }
            }
            if (autoPullEnabled) {
                updates.stream()
                        .filter(update -> !update.isRunning())
                        .filter(update -> update.getStatus() == DeploymentUpdateEntity.Status.DISCOVERED
                                || update.getStatus() == DeploymentUpdateEntity.Status.PULL_FAILED)
                        .forEach(update -> queueAutomaticPull(update));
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

    private void queueAutomaticPull(DeploymentUpdateEntity update) {
        update.setRunning(true);
        update.setStatus(DeploymentUpdateEntity.Status.PULLING);
        update.setMessage("Downloading image");
        update.setUpdatedAt(Instant.now());
        DeploymentUpdateEntity saved = repository.save(update);
        DeploymentUpdateEntity queued = saved == null ? update : saved;
        eventPublisher.publishEvent(new DeploymentUpdatePullRequestedEvent(this, queued.getId()));
    }

    private static DeploymentUpdateDto toDto(DeploymentUpdateEntity update) {
        return new DeploymentUpdateDto(update.getDeploymentName(), update.getService(), update.getImage(),
                update.isRunning(), update.getStatus() == null ? "DISCOVERED" : update.getStatus().name(),
                update.getMessage(), update.getDigest(), update.getVersion());
    }
}