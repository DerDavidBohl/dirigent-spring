package org.davidbohl.dirigent.deployments.updates.discovery;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.davidbohl.dirigent.deployments.config.model.Deployment;
import org.davidbohl.dirigent.deployments.updates.registry.ContainerRegistryClient;
import org.davidbohl.dirigent.deployments.updates.discovery.model.DockerImageContainer;
import org.davidbohl.dirigent.deployments.updates.discovery.model.DockerImageReference;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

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
        when(registryClient.getImageVersion(DockerImageReference.parse("example.test/app:latest").orElseThrow(), "sha256:new"))
                .thenReturn("2.4.0");
        when(registryClient.getRegistryDigest(DockerImageReference.parse("example.test/worker:latest").orElseThrow()))
                .thenReturn("sha256:same");

        var result = discovery.scan(deployment);

        assertTrue(result.complete());
        assertEquals(List.of(new DockerImageUpdateDiscovery.Candidate("api", "web", "example.test/app:latest", "sha256:new", "2.4.0")),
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

        @Test
        void logsContainerListingExceptionWithStackTrace() {
                RuntimeException failure = new IllegalStateException("docker socket unavailable");
                when(containerSource.findContainers(deployment)).thenThrow(failure);
                Logger logger = (Logger) LoggerFactory.getLogger(DockerImageUpdateDiscovery.class);
                ListAppender<ILoggingEvent> appender = new ListAppender<>();
                appender.start();
                logger.addAppender(appender);
                try {
                        var result = discovery.scan(deployment);

                        assertFalse(result.complete());
                        assertEquals(1, appender.list.size());
                            assertEquals(failure.getMessage(), appender.list.getFirst().getThrowableProxy().getMessage());
                        assertTrue(appender.list.getFirst().getFormattedMessage().contains("deployment api"));
                } finally {
                        logger.detachAppender(appender);
                        appender.stop();
                }
        }

        @Test
        void logsRegistryLookupExceptionWithStackTrace() {
                RuntimeException failure = new IllegalStateException("registry unavailable");
                when(containerSource.findContainers(deployment)).thenReturn(List.of(
                                new DockerImageContainer("web", "example.test/app:latest", "sha256:old")));
                when(registryClient.getRegistryDigest(DockerImageReference.parse("example.test/app:latest").orElseThrow()))
                                .thenThrow(failure);
                Logger logger = (Logger) LoggerFactory.getLogger(DockerImageUpdateDiscovery.class);
                ListAppender<ILoggingEvent> appender = new ListAppender<>();
                appender.start();
                logger.addAppender(appender);
                try {
                        var result = discovery.scan(deployment);

                        assertFalse(result.complete());
                        assertEquals(1, appender.list.size());
                            assertEquals(failure.getMessage(), appender.list.getFirst().getThrowableProxy().getMessage());
                        assertTrue(appender.list.getFirst().getFormattedMessage().contains("deployment api service web"));
                } finally {
                        logger.detachAppender(appender);
                        appender.stop();
                }
        }
}