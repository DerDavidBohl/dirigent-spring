package org.davidbohl.dirigent.deployments.updates.discovery.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DockerImageReferenceTest {

    @Test
    void parsesDockerHubOfficialImageAndDefaultTag() {
        var image = DockerImageReference.parse("nginx").orElseThrow();

        assertEquals("https://registry-1.docker.io/v2", image.registryEndpoint());
        assertEquals("library/nginx", image.repository());
        assertEquals("latest", image.reference());
    }

    @Test
    void parsesCustomRegistryPortAndTag() {
        var image = DockerImageReference.parse("registry.example:5000/team/app:1.2").orElseThrow();

        assertEquals("https://registry.example:5000/v2", image.registryEndpoint());
        assertEquals("team/app", image.repository());
        assertEquals("1.2", image.reference());
    }

    @Test
    void parsesDigestReferencesAndRejectsLocalImageIds() {
        var image = DockerImageReference.parse("ghcr.io/team/app@sha256:" + "a".repeat(64)).orElseThrow();

        assertEquals("sha256:" + "a".repeat(64), image.reference());
        assertTrue(DockerImageReference.parse("sha256:" + "a".repeat(64)).isEmpty());
    }
}