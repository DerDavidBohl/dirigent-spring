package org.davidbohl.dirigent.deployments.updates;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;

import org.davidbohl.dirigent.deployments.config.DeploymentsConfigurationProvider;
import org.davidbohl.dirigent.deployments.config.model.Deployment;
import org.davidbohl.dirigent.deployments.config.model.DeploynentConfiguration;
import org.davidbohl.dirigent.deployments.notification.NotificationService;
import org.davidbohl.dirigent.deployments.updates.dto.DeploymentUpdateDto;
import org.davidbohl.dirigent.deployments.updates.entity.DeploymentUpdateEntity;
import org.junit.jupiter.api.Test;

class DeploymentUpdateServiceTest {

    private final DeploymentUpdateRepository repository = mock(DeploymentUpdateRepository.class);
    private final DockerImageUpdateDiscovery discovery = mock(DockerImageUpdateDiscovery.class);
    private final DeploymentsConfigurationProvider configurationProvider = mock(DeploymentsConfigurationProvider.class);
    private final DeploymentUpdateApplyService applyService = mock(DeploymentUpdateApplyService.class);
    private final NotificationService notificationService = mock(NotificationService.class);
    private final DeploymentUpdateService service = new DeploymentUpdateService(
            repository, discovery, configurationProvider, applyService, notificationService);
    private final Deployment deployment = new Deployment("api", "https://example.test/config.git", 0, null);

    @Test
    void persistsNewCandidatesAsDiscovered() {
        when(configurationProvider.getConfiguration()).thenReturn(new DeploynentConfiguration(List.of(deployment), true));
        when(discovery.scan(deployment)).thenReturn(new DockerImageUpdateDiscovery.ScanResult(
                List.of(new DockerImageUpdateDiscovery.Candidate("api", "web", "example.test/app:latest")), true));
        when(repository.findAllByDeploymentNameAndServiceAndImage("api", "web", "example.test/app:latest"))
                .thenReturn(List.of());
        when(repository.findAllByDeploymentName("api")).thenReturn(List.of());

        service.requestScan();

        var saved = org.mockito.ArgumentCaptor.forClass(DeploymentUpdateEntity.class);
        verify(repository).save(saved.capture());
        assertEquals(DeploymentUpdateEntity.Status.DISCOVERED, saved.getValue().getStatus());
        assertEquals("A newer image is available", saved.getValue().getMessage());
        verify(notificationService).sendNotice("Image update available: api/web", "example.test/app:latest");
    }

    @Test
    void incompleteScanDoesNotDeleteExistingResults() {
        when(configurationProvider.getConfiguration()).thenReturn(new DeploynentConfiguration(List.of(deployment), true));
        when(discovery.scan(deployment)).thenReturn(new DockerImageUpdateDiscovery.ScanResult(List.of(), false));

        service.requestScan();

        org.mockito.Mockito.verify(repository, org.mockito.Mockito.never()).findAllByDeploymentName("api");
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

        service.requestScan();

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

                service.requestScan();

                assertEquals(DeploymentUpdateEntity.Status.DISCOVERED, completed.getStatus());
                assertEquals("A newer image is still available", completed.getMessage());
                verify(repository).save(completed);
        }

    @Test
    void queuesOnlyAnExistingUpdateAndMarksItRunning() {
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
        verify(applyService).apply(id);
    }

    @Test
    void rejectsUpdatesThatAreNoLongerAvailable() {
        when(repository.findAllByDeploymentNameAndServiceAndImage("api", "web", "example.test/app:latest"))
                .thenReturn(List.of());

        assertThrows(IllegalArgumentException.class,
                () -> service.runDeploymentUpdate(new DeploymentUpdateDto(
                        "api", "web", "example.test/app:latest", false, "DISCOVERED", null)));
    }
}