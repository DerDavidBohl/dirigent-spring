package org.davidbohl.dirigent.deployments.updates.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;

import org.davidbohl.dirigent.deployments.config.DeploymentsConfigurationProvider;
import org.davidbohl.dirigent.deployments.config.model.Deployment;
import org.davidbohl.dirigent.deployments.config.model.DeploynentConfiguration;
import org.davidbohl.dirigent.deployments.notification.NotificationService;
import org.davidbohl.dirigent.deployments.updates.api.dto.DeploymentUpdateDto;
import org.davidbohl.dirigent.deployments.updates.api.dto.DeploymentUpdateCheckStatus;
import org.davidbohl.dirigent.deployments.updates.discovery.DockerImageUpdateDiscovery;
import org.davidbohl.dirigent.deployments.updates.persistence.entity.DeploymentUpdateEntity;
import org.davidbohl.dirigent.deployments.updates.persistence.DeploymentUpdateRepository;
import org.davidbohl.dirigent.deployments.updates.event.DeploymentUpdateApplyRequestedEvent;
import org.davidbohl.dirigent.deployments.updates.event.DeploymentUpdatePullRequestedEvent;
import org.davidbohl.dirigent.deployments.updates.event.DeploymentUpdateScanRequestedEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.context.ApplicationEventPublisher;
import org.mockito.InOrder;
import org.springframework.test.util.ReflectionTestUtils;

class DeploymentUpdateServiceTest {

    private final DeploymentUpdateRepository repository = mock(DeploymentUpdateRepository.class);
    private final DockerImageUpdateDiscovery discovery = mock(DockerImageUpdateDiscovery.class);
    private final DeploymentsConfigurationProvider configurationProvider = mock(DeploymentsConfigurationProvider.class);
    private final NotificationService notificationService = mock(NotificationService.class);
    private final ApplicationEventPublisher eventPublisher = mock(ApplicationEventPublisher.class);
    private final DeploymentUpdateService service = new DeploymentUpdateService(
                        repository, discovery, configurationProvider, notificationService, eventPublisher);
    private final Deployment deployment = new Deployment("api", "https://example.test/config.git", 0, null);

        @BeforeEach
        void setUp() {
                ReflectionTestUtils.setField(service, "autoPullEnabled", false);
        }

    @Test
    void persistsNewCandidatesAsDiscovered() {
        when(configurationProvider.getConfiguration()).thenReturn(new DeploynentConfiguration(List.of(deployment), true));
        when(discovery.scan(deployment)).thenReturn(new DockerImageUpdateDiscovery.ScanResult(
                List.of(new DockerImageUpdateDiscovery.Candidate("api", "web", "example.test/app:latest")), true));
        when(repository.findAllByDeploymentNameAndServiceAndImage("api", "web", "example.test/app:latest"))
                .thenReturn(List.of());
        when(repository.findAllByDeploymentName("api")).thenReturn(List.of());

        service.scanRequested(new DeploymentUpdateScanRequestedEvent(this));

        var saved = org.mockito.ArgumentCaptor.forClass(DeploymentUpdateEntity.class);
        verify(repository).save(saved.capture());
        assertEquals(DeploymentUpdateEntity.Status.DISCOVERED, saved.getValue().getStatus());
        assertEquals("A newer image is available", saved.getValue().getMessage());
        verify(notificationService).sendNotice("Image update available: api/web", "example.test/app:latest");
    }

        @Test
        void queuesAutomaticPullForNewCandidatesWhenEnabled() {
                ReflectionTestUtils.setField(service, "autoPullEnabled", true);
                when(configurationProvider.getConfiguration()).thenReturn(new DeploynentConfiguration(List.of(deployment), true));
                when(discovery.scan(deployment)).thenReturn(new DockerImageUpdateDiscovery.ScanResult(
                                List.of(new DockerImageUpdateDiscovery.Candidate("api", "web", "example.test/app:latest")), true));
                when(repository.findAllByDeploymentNameAndServiceAndImage("api", "web", "example.test/app:latest"))
                                .thenReturn(List.of());
                when(repository.save(org.mockito.ArgumentMatchers.any(DeploymentUpdateEntity.class))).thenAnswer(invocation -> {
                        DeploymentUpdateEntity update = invocation.getArgument(0);
                        ReflectionTestUtils.setField(update, "id", UUID.randomUUID());
                        return update;
                });

                service.scanRequested(new DeploymentUpdateScanRequestedEvent(this));

                var saved = org.mockito.ArgumentCaptor.forClass(DeploymentUpdateEntity.class);
                verify(repository, org.mockito.Mockito.times(2)).save(saved.capture());
                DeploymentUpdateEntity queued = saved.getAllValues().get(1);
                assertEquals(DeploymentUpdateEntity.Status.PULLING, queued.getStatus());
                org.mockito.ArgumentCaptor<org.springframework.context.ApplicationEvent> event =
                        org.mockito.ArgumentCaptor.forClass(org.springframework.context.ApplicationEvent.class);
                verify(eventPublisher).publishEvent(event.capture());
                org.junit.jupiter.api.Assertions.assertTrue(event.getValue() instanceof DeploymentUpdatePullRequestedEvent);
                assertEquals(queued.getId(), ((DeploymentUpdatePullRequestedEvent) event.getValue()).updateId());
        }

        @Test
        void doesNotQueueAutomaticPullWhenDisabled() {
                ReflectionTestUtils.setField(service, "autoPullEnabled", false);
                when(configurationProvider.getConfiguration()).thenReturn(new DeploynentConfiguration(List.of(deployment), true));
                when(discovery.scan(deployment)).thenReturn(new DockerImageUpdateDiscovery.ScanResult(
                                List.of(new DockerImageUpdateDiscovery.Candidate("api", "web", "example.test/app:latest")), true));
                when(repository.findAllByDeploymentNameAndServiceAndImage("api", "web", "example.test/app:latest"))
                                .thenReturn(List.of());

                service.scanRequested(new DeploymentUpdateScanRequestedEvent(this));

                org.mockito.Mockito.verify(eventPublisher, org.mockito.Mockito.never())
                        .publishEvent(org.mockito.ArgumentMatchers.any(DeploymentUpdatePullRequestedEvent.class));
        }

    @Test
    void incompleteScanDoesNotDeleteExistingResults() {
        when(configurationProvider.getConfiguration()).thenReturn(new DeploynentConfiguration(List.of(deployment), true));
        when(discovery.scan(deployment)).thenReturn(new DockerImageUpdateDiscovery.ScanResult(List.of(), false));

        service.scanRequested(new DeploymentUpdateScanRequestedEvent(this));

        org.mockito.Mockito.verify(repository, org.mockito.Mockito.never()).findAllByDeploymentName("api");
    }

    @Test
    void admitsOnlyOneScanAndReportsItsRunningState() {
        assertTrue(service.requestScan());
        assertEquals(new DeploymentUpdateCheckStatus(true), service.getCheckStatus());
        assertTrue(service.requestScan());
        verify(eventPublisher, org.mockito.Mockito.times(1))
                                .publishEvent(org.mockito.ArgumentMatchers.any(DeploymentUpdateScanRequestedEvent.class));
        }

        @Test
        void clearsScanRunningStatusAfterScanCompletes() {
                when(configurationProvider.getConfiguration()).thenReturn(new DeploynentConfiguration(List.of(), true));

                service.scanRequested(new DeploymentUpdateScanRequestedEvent(this));

                assertEquals(new DeploymentUpdateCheckStatus(false), service.getCheckStatus());
    }

    @Test
    void removesStaleSuccessfulRowsAtStartup() {
        service.markInterruptedUpdatesFailed();

        verify(repository).deleteAllByStatus(DeploymentUpdateEntity.Status.SUCCEEDED);
    }

    @Test
    void removesPreviouslyFoundUpdatesWhenACompleteScanNoLongerFindsThem() {
        DeploymentUpdateEntity stale = new DeploymentUpdateEntity();
        stale.setDeploymentName("api");
        stale.setService("web");
        stale.setImage("example.test/app:latest");
        stale.setStatus(DeploymentUpdateEntity.Status.DISCOVERED);
        when(configurationProvider.getConfiguration()).thenReturn(new DeploynentConfiguration(List.of(deployment), true));
        when(discovery.scan(deployment)).thenReturn(new DockerImageUpdateDiscovery.ScanResult(List.of(), true));
        when(repository.findAllByDeploymentName("api")).thenReturn(List.of(stale));

        service.scanRequested(new DeploymentUpdateScanRequestedEvent(this));

        verify(repository).delete(stale);
    }

        @Test
        void makesAStillCurrentCandidateActionableAfterPriorSuccess() {
                DeploymentUpdateEntity completed = new DeploymentUpdateEntity();
                completed.setDeploymentName("api");
                completed.setService("web");
                completed.setImage("example.test/app:latest");
                completed.setStatus(DeploymentUpdateEntity.Status.SUCCEEDED);
                completed.setMessage("Image update applied");
                when(configurationProvider.getConfiguration()).thenReturn(new DeploynentConfiguration(List.of(deployment), true));
                when(discovery.scan(deployment)).thenReturn(new DockerImageUpdateDiscovery.ScanResult(
                                List.of(new DockerImageUpdateDiscovery.Candidate("api", "web", "example.test/app:latest")), true));
                when(repository.findAllByDeploymentNameAndServiceAndImage("api", "web", "example.test/app:latest"))
                                .thenReturn(List.of(completed));

                service.scanRequested(new DeploymentUpdateScanRequestedEvent(this));

                verify(repository).deleteAll(List.of(completed));
                var saved = org.mockito.ArgumentCaptor.forClass(DeploymentUpdateEntity.class);
                verify(repository).save(saved.capture());
                assertEquals(DeploymentUpdateEntity.Status.DISCOVERED, saved.getValue().getStatus());
        }

    @Test
        void commitsRunningStateBeforeDispatchingApplyWork() {
        UUID id = UUID.randomUUID();
        DeploymentUpdateEntity update = new DeploymentUpdateEntity();
        update.setId(id);
        update.setDeploymentName("api");
        update.setService("web");
        update.setImage("example.test/app:latest");
        update.setStatus(DeploymentUpdateEntity.Status.DISCOVERED);
        when(repository.findAllByDeploymentNameAndServiceAndImage("api", "web", "example.test/app:latest"))
                .thenReturn(List.of(update));

        service.runDeploymentUpdate(new DeploymentUpdateDto("api", "web", "example.test/app:latest", false,
                "DISCOVERED", "A newer image is available"));

        assertEquals(DeploymentUpdateEntity.Status.RUNNING, update.getStatus());
        InOrder order = org.mockito.Mockito.inOrder(repository, eventPublisher);
        order.verify(repository).save(update);
        var event = org.mockito.ArgumentCaptor.forClass(org.springframework.context.ApplicationEvent.class);
        order.verify(eventPublisher).publishEvent(event.capture());
        org.junit.jupiter.api.Assertions.assertTrue(event.getValue() instanceof DeploymentUpdateApplyRequestedEvent);
        assertEquals(id, ((DeploymentUpdateApplyRequestedEvent) event.getValue()).updateId());
    }

    @Test
    void rejectsUpdatesThatAreNoLongerAvailable() {
        when(repository.findAllByDeploymentNameAndServiceAndImage("api", "web", "example.test/app:latest"))
                .thenReturn(List.of());

        assertThrows(IllegalArgumentException.class,
                () -> service.runDeploymentUpdate(new DeploymentUpdateDto(
                        "api", "web", "example.test/app:latest", false, "DISCOVERED", null)));
    }

    @Test
    void queuesApplyWhileImageIsPulling() {
        DeploymentUpdateEntity update = new DeploymentUpdateEntity();
        update.setId(UUID.randomUUID());
        update.setRunning(true);
        update.setStatus(DeploymentUpdateEntity.Status.PULLING);
        when(repository.findAllByDeploymentNameAndServiceAndImage("api", "web", "example.test/app:latest"))
                .thenReturn(List.of(update));
        when(repository.transitionSelection(org.mockito.ArgumentMatchers.eq("api"),
                org.mockito.ArgumentMatchers.eq("web"), org.mockito.ArgumentMatchers.eq("example.test/app:latest"),
                org.mockito.ArgumentMatchers.eq(DeploymentUpdateEntity.Status.PULLING),
                org.mockito.ArgumentMatchers.eq(DeploymentUpdateEntity.Status.APPLY_QUEUED),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any())).thenReturn(1);

        service.runDeploymentUpdate(new DeploymentUpdateDto("api", "web", "example.test/app:latest", true, "PULLING", null));

        verify(eventPublisher, org.mockito.Mockito.never())
                .publishEvent(org.mockito.ArgumentMatchers.any(DeploymentUpdateApplyRequestedEvent.class));
    }

        @Test
        void refreshesMetadataAndDownloadedStatusWhenTagMoves() {
                DeploymentUpdateEntity update = new DeploymentUpdateEntity();
                update.setDigest("sha256:old");
                update.setVersion("1.0");
                update.setStatus(DeploymentUpdateEntity.Status.PULLED);
                when(configurationProvider.getConfiguration()).thenReturn(new DeploynentConfiguration(List.of(deployment), true));
                when(discovery.scan(deployment)).thenReturn(new DockerImageUpdateDiscovery.ScanResult(
                                List.of(new DockerImageUpdateDiscovery.Candidate("api", "web", "example.test/app:latest", "sha256:new", "2.0")), true));
                when(repository.findAllByDeploymentNameAndServiceAndImage("api", "web", "example.test/app:latest"))
                                .thenReturn(List.of(update));

                service.scanRequested(new DeploymentUpdateScanRequestedEvent(this));

                assertEquals("sha256:new", update.getDigest());
                assertEquals("2.0", update.getVersion());
                assertEquals(DeploymentUpdateEntity.Status.DISCOVERED, update.getStatus());
                verify(repository).save(update);
        }
}