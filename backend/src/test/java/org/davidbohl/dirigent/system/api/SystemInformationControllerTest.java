package org.davidbohl.dirigent.system.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.davidbohl.dirigent.system.SystemInformation;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;

class SystemInformationControllerTest {

    @Test
    void reportsTheRunningBuildVersion() {
        BuildProperties buildProperties = mock(BuildProperties.class);
        when(buildProperties.getVersion()).thenReturn("4.0.0-SNAPSHOT");
        ObjectProvider<BuildProperties> provider = providerOf(buildProperties);
        SystemInformationController controller = new SystemInformationController(provider,
                "edge", "https://git.example.test/deployments.git");

        SystemInformation information = controller.get();

        assertEquals("edge", information.instanceName());
        assertEquals("https://git.example.test/deployments.git", information.gitUrl());
        assertEquals("4.0.0-SNAPSHOT", information.version());
    }

    @Test
    void returnsAnEmptyVersionWhenBuildMetadataIsUnavailable() {
        ObjectProvider<BuildProperties> provider = providerOf(null);
        SystemInformationController controller = new SystemInformationController(provider,
                "edge", "");

        assertEquals("", controller.get().version());
    }

    @SuppressWarnings("unchecked")
    private static ObjectProvider<BuildProperties> providerOf(BuildProperties properties) {
        ObjectProvider<BuildProperties> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(Optional.ofNullable(properties).orElse(null));
        return provider;
    }
}