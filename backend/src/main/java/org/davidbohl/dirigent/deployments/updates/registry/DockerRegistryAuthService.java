package org.davidbohl.dirigent.deployments.updates.registry;

import java.util.List;
import java.util.concurrent.TimeUnit;

import org.davidbohl.dirigent.deployments.updates.pull.ImagePullTimeoutException;
import org.davidbohl.dirigent.utility.process.ProcessResult;
import org.davidbohl.dirigent.utility.process.ProcessRunner;
import org.springframework.stereotype.Service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Runs "docker login" for all configured registries so that "docker compose up"
 * pulls of private images succeed, in addition to the update checks.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class DockerRegistryAuthService {

    private final RegistryAuthProperties registryAuthProperties;
    private final ProcessRunner processRunner;

    public void loginToConfiguredRegistries() {
        for (RegistryAuthProperties.Registry registry : registryAuthProperties.getRegistries()) {
            try {
                login(registry, 0);
            } catch (RegistryAuthenticationException e) {
                // QUA-001: Registry authentication failures are warnings, not unrelated start failures.
                log.warn(e.getMessage());
            }
        }
    }

    public void loginToConfiguredRegistries(long timeoutMs) {
        long start = System.nanoTime();
        for (RegistryAuthProperties.Registry registry : registryAuthProperties.getRegistries()) {
            long remainingMs = timeoutMs - TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
            if (remainingMs <= 0) {
                throw new ImagePullTimeoutException();
            }
            try {
                login(registry, remainingMs);
            } catch (RegistryAuthenticationException exception) {
                log.warn(exception.getMessage());
            }
        }
    }

    // SEC-002: Scope credentials to the configured registry host and send the password on stdin.
    private void login(RegistryAuthProperties.Registry registry, long timeoutMs) {
        if (registry.getHost() == null || registry.getUsername() == null || registry.getPassword() == null) {
            throw new RegistryAuthenticationException("Incomplete credentials for registry " + registry.getHost());
        }

        List<String> commandArgs = List.of("docker", "login", registry.getHost(), "-u", registry.getUsername(), "--password-stdin");
        ProcessResult result = timeoutMs > 0
            ? processRunner.executeCommandWithStdin(commandArgs, registry.getPassword(), timeoutMs)
            : processRunner.executeCommandWithStdin(commandArgs, registry.getPassword());

        if (result.timedOut()) {
            throw new ImagePullTimeoutException();
        }

        if (result.exitCode() != 0) {
            throw new RegistryAuthenticationException(
                    "Failed to login to registry " + registry.getHost() + ": " + result.stderr());
        } else {
            log.info("Logged in to registry {}", registry.getHost());
        }
    }
}
