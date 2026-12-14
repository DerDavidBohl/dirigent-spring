package org.davidbohl.dirigent.deployments.updates;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;

import org.davidbohl.dirigent.deployments.config.model.Deployment;
import org.davidbohl.dirigent.deployments.updates.model.DockerImageContainer;
import org.davidbohl.dirigent.deployments.updates.model.DockerImageReference;
import org.junit.jupiter.api.Test;

class DockerImageUpdateDiscoveryTest {

    private final DockerContainerSource containerSource = mock(DockerContainerSource.class);
    private final ContainerRegistryClient registryClient = mock(ContainerRegistryClient.class);
    private final DockerImageUpdateDiscovery discovery = new DockerImageUpdateDiscovery(containerSource, registryClient);
    private final Deployment deployment = new Deployment("api", "https://example.test/config.git", 0, null);

    @Test
    void reportsOnlyImagesWithDifferentRegistryConfigDigests() {
        when(containerSource.findContainers(deployment)).thenReturn(List.of(
                new DockerImageContainer("web", "example.test/app:latest", "sha256:old"),
                new DockerImageContainer("worker", "example.test/worker:latest", "sha256:same")));
        when(registryClient.getRegistryDigest(DockerImageReference.parse("example.test/app:latest").orElseThrow()))
                .thenReturn("sha256:new");
        when(registryClient.getRegistryDigest(DockerImageReference.parse("example.test/worker:latest").orElseThrow()))
                .thenReturn("sha256:same");

        var result = discovery.scan(deployment);

        assertTrue(result.complete());
        assertEquals(List.of(new DockerImageUpdateDiscovery.Candidate("api", "web", "example.test/app:latest")),
                result.updates());
    }

    @Test
    void marksScanIncompleteWhenRegistryLookupFails() {
        when(containerSource.findContainers(deployment)).thenReturn(List.of(
                new DockerImageContainer("web", "example.test/app:latest", "sha256:old")));
        when(registryClient.getRegistryDigest(DockerImageReference.parse("example.test/app:latest").orElseThrow()))
                .thenThrow(new IllegalArgumentException("registry unavailable"));

        var result = discovery.scan(deployment);

        assertFalse(result.complete());
        assertTrue(result.updates().isEmpty());
    }
}