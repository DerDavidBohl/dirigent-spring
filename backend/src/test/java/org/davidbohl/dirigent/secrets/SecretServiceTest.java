package org.davidbohl.dirigent.secrets;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.davidbohl.dirigent.deployments.management.event.MultipleNamedDeploymentsStartRequestedEvent;
import org.davidbohl.dirigent.secrets.entity.SecretEntity;
import org.davidbohl.dirigent.secrets.model.SecretValueStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.ApplicationEventPublisher;

class SecretServiceTest {

    @TempDir
    Path tempDir;

    @ParameterizedTest
    @ValueSource(strings = {"DOCKER_HOST", "docker_host", "DOCKER_CONFIG", "LD_PRELOAD", "DYLD_INSERT_LIBRARIES",
            "PATH", "path", "COMPOSE_FILE", "BUILDKIT_HOST", "HTTPS_PROXY", "XDG_CONFIG_HOME", "JAVA_TOOL_OPTIONS",
            "DIRIGENT_DEPLOYMENT_DIR"})
    void rejectsReservedEnvironmentVariables(String name) {
        assertThrows(IllegalArgumentException.class, () -> SecretService.validateEnvironmentVariable(name, Map.of()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "1INVALID", "FOO-BAR", "FOO=BAR", "FOO BAR"})
    void rejectsMalformedEnvironmentVariableNames(String name) {
        assertThrows(IllegalArgumentException.class, () -> SecretService.validateEnvironmentVariable(name, Map.of()));
    }

    @Test
    void rejectsNullEnvironmentVariableName() {
        assertThrows(IllegalArgumentException.class, () -> SecretService.validateEnvironmentVariable(null, Map.of()));
    }

    @Test
    void rejectsNamesPresentInTheHostEnvironment() {
        assertThrows(IllegalArgumentException.class,
                () -> SecretService.validateEnvironmentVariable("CUSTOM_HOST_VAR", Map.of("CUSTOM_HOST_VAR", "x")));
    }

    @Test
    void acceptsOrdinaryApplicationEnvironmentVariables() {
        assertDoesNotThrow(() -> SecretService.validateEnvironmentVariable("DATABASE_PASSWORD", Map.of()));
        assertDoesNotThrow(() -> SecretService.validateEnvironmentVariable("APP_API_KEY", Map.of()));
    }

    @Test
    void rejectedSaveStoresNothingAndRestartsNothing() throws Exception {
        SecretRepository repository = mock(SecretRepository.class);
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
        SecretService service = newService(repository, publisher);

        assertThrows(IllegalArgumentException.class,
                () -> service.saveSecret("override", "DOCKER_HOST", "tcp://example:2375", List.of("app"), true));

        verifyNoInteractions(repository, publisher);
    }

    @Test
    void storedInvalidEnvironmentVariableBlocksDeploymentEnvironment() throws Exception {
        SecretRepository repository = mock(SecretRepository.class);
        SecretEntity stored = new SecretEntity();
        stored.setKey("override");
        stored.setEnvironmentVariable("LD_PRELOAD");
        stored.setEncryptedValue("v1:ignored");
        stored.setValueStatus(SecretValueStatus.STORED.name());
        when(repository.findAllByDeploymentsContaining("app")).thenReturn(List.of(stored));
        SecretService service = newService(repository, mock(ApplicationEventPublisher.class));

        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> service.getAllSecretsAsEnvironmentVariableMapByDeployment("app"));
        assertTrue(exception.getMessage().contains("'override'"));
    }

    @Test
    void validSaveIsPersistedAndRestartRequested() throws Exception {
        SecretRepository repository = mock(SecretRepository.class);
        when(repository.findById("db")).thenReturn(java.util.Optional.empty());
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
        SecretService service = newService(repository, publisher);

        service.saveSecret("db", "SECRET_TEST_DB_PASSWORD", "value", List.of("app"), true);

        verify(repository).save(any(SecretEntity.class));
        verify(publisher).publishEvent(any(MultipleNamedDeploymentsStartRequestedEvent.class));
    }

    private SecretService newService(SecretRepository repository, ApplicationEventPublisher publisher)
            throws Exception {
        return new SecretService(tempDir.resolve("secrets.key").toString(), repository, publisher);
    }
}
