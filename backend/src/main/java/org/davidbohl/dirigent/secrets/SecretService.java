package org.davidbohl.dirigent.secrets;

import lombok.extern.slf4j.Slf4j;

import org.davidbohl.dirigent.deployments.management.event.MultipleNamedDeploymentsStartRequestedEvent;
import org.davidbohl.dirigent.secrets.entity.SecretEntity;
import org.davidbohl.dirigent.secrets.model.SecretDto;
import org.davidbohl.dirigent.secrets.model.SecretValueStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;


@Service
@Slf4j
public class SecretService {

    private static final Pattern ENV_VAR_NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");
    private static final Set<String> RESERVED_ENV_VARS = Set.of(
            "PATH", "HOME", "SHELL", "TMPDIR", "IFS", "ENV", "BASH_ENV", "SSH_AUTH_SOCK",
            "DIRIGENT_DEPLOYMENT_DIR",
            "HTTP_PROXY", "HTTPS_PROXY", "NO_PROXY", "ALL_PROXY",
            "SSL_CERT_FILE", "SSL_CERT_DIR",
            "JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS");
    private static final List<String> RESERVED_ENV_PREFIXES = List.of(
            "LD_", "DYLD_", "COMPOSE_", "DOCKER_", "BUILDKIT_", "XDG_");

    private final SecretCipher cipher;
    private final SecretRepository secretRepository;
    private final ApplicationEventPublisher applicationEventPublisher;

    public SecretService(@Value("${dirigent.secrets.storage-key-file:data/secrets.key}") String keyFile, SecretRepository secretRepository, ApplicationEventPublisher applicationEventPublisher) throws Exception {
        this.secretRepository = secretRepository;
        this.applicationEventPublisher = applicationEventPublisher;
        byte[] key = SecretStorageKeyFile.loadOrCreate(Path.of(keyFile).toAbsolutePath().normalize());
        this.cipher = new SecretCipher(key);
    }

    public void saveSecret(String key, String environmentVariable, String value, List<String> deployments, boolean restartDeployments) {
        validateEnvironmentVariable(environmentVariable);
        try {

            SecretEntity secret = secretRepository.findById(key).orElseGet(() -> {
                SecretEntity created = new SecretEntity();
                created.setKey(key);
                return created;
            });

            List<String> oldDeployments = new ArrayList<>(secret.getDeployments() == null ? List.of() : secret.getDeployments());
            secret.setDeployments(deployments);
            secret.setEnvironmentVariable(environmentVariable);

            if (value == null) {
                secret.setEncryptedValue(null);
                secret.setValueStatus(SecretValueStatus.MISSING.name());
            } else {
                secret.setEncryptedValue(cipher.encrypt(key, value));
                secret.setValueStatus(SecretValueStatus.STORED.name());
            }

            secretRepository.save(secret);

            log.info("Saved secret {}", key);

            if (restartDeployments) {

                List<String> deploymentsToRestart = new HashSet<>(
                    Stream.concat(oldDeployments.stream(), deployments.stream()).toList()).stream().toList();

                applicationEventPublisher.publishEvent(
                        new MultipleNamedDeploymentsStartRequestedEvent(this, deploymentsToRestart, true));
            }
        } catch (Exception e) {
            throw new RuntimeException("Saving secret failed", e);
        }
    }

    public Map<String, String> getAllSecretsAsEnvironmentVariableMapByDeployment(String deployment) { 
        List<SecretEntity> secrets = secretRepository.findAllByDeploymentsContaining(deployment);
        Map<String, String> result = new HashMap<>();

        for (SecretEntity secret : secrets) {
            if (isMissing(secret)) {
                throw new IllegalStateException("Deployment '" + deployment
                        + "' cannot start because secret '" + secret.getKey() + "' is missing");
            }
            try {
                validateEnvironmentVariable(secret.getEnvironmentVariable());
            } catch (IllegalArgumentException ex) {
                throw new IllegalStateException("Deployment '" + deployment
                        + "' cannot start because secret '" + secret.getKey()
                        + "' uses an invalid or reserved environment variable name");
            }
            try {
                result.put(secret.getEnvironmentVariable(), cipher.decrypt(secret.getKey(), secret.getEncryptedValue()));
            } catch (Exception ex) {
                log.error("Failed to decrypt secret {} for deployment {}", secret.getKey(), deployment);
                throw new RuntimeException(ex);
            }
        }
        return result;
    }

    public boolean hasMissingSecrets(String deployment) {
        return secretRepository.findAllByDeploymentsContaining(deployment).stream().anyMatch(this::isMissing);
    }

    public List<String> getMissingSecretNames(String deployment) {
        return secretRepository.findAllByDeploymentsContaining(deployment).stream()
                .filter(this::isMissing)
                .map(SecretEntity::getKey)
                .sorted()
                .toList();
    }

    // QUA-002, UX-003: Standard secret listings omit stored values.
    public List<SecretDto> getAllSecretsWithoutValues() {
        return secretRepository.findAll().stream().map(secret -> new SecretDto(
                secret.getKey(),
                secret.getEnvironmentVariable(),
                null,
                secret.getDeployments(),
                isMissing(secret) ? SecretValueStatus.MISSING : SecretValueStatus.STORED
        )).toList();
    }

    public void deleteSecret(String key, boolean restartDeployments) {
        Optional<SecretEntity> byId = secretRepository.findById(key);
        if (byId.isEmpty()) {
            return;
        }
        SecretEntity secret = byId.get();
        secretRepository.deleteById(key);
        log.debug("Deleted secret {}", key);
        if (restartDeployments) {
            applicationEventPublisher.publishEvent(
                    new MultipleNamedDeploymentsStartRequestedEvent(this, secret.getDeployments(), true));
        }
    }

    private boolean isMissing(SecretEntity secret) {
        if (SecretValueStatus.MISSING.name().equals(secret.getValueStatus())) {
            return true;
        }
        return secret.getEncryptedValue() == null;
    }

    static void validateEnvironmentVariable(String name) {
        validateEnvironmentVariable(name, System.getenv());
    }

    static void validateEnvironmentVariable(String name, Map<String, String> hostEnvironment) {
        if (name == null || !ENV_VAR_NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("Invalid environment variable name");
        }
        String upper = name.toUpperCase(Locale.ROOT);
        if (RESERVED_ENV_VARS.contains(upper)
                || RESERVED_ENV_PREFIXES.stream().anyMatch(upper::startsWith)
                || hostEnvironment.containsKey(name)) {
            throw new IllegalArgumentException("Environment variable '" + name + "' is reserved");
        }
    }
}

