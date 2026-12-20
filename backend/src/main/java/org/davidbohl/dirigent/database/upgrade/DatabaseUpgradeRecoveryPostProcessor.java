package org.davidbohl.dirigent.database.upgrade;

import java.nio.file.Path;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Runs legacy-ciphertext recovery before JPA, scheduling, or request serving starts. */
public final class DatabaseUpgradeRecoveryPostProcessor implements EnvironmentPostProcessor, Ordered {

    private static final Logger LOG = LoggerFactory.getLogger(DatabaseUpgradeRecoveryPostProcessor.class);

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 100;
    }

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        String url = environment.getProperty("spring.datasource.url", "");
        if (!url.startsWith("jdbc:sqlite:") || url.contains("mode=memory")) {
            return;
        }
        String name = url.substring("jdbc:sqlite:".length());
        int query = name.indexOf('?');
        if (query >= 0) name = name.substring(0, query);
        if (name.isBlank()) return;

        Path database = Path.of(name).toAbsolutePath().normalize();
        Path keyFile = Path.of(environment.getProperty("dirigent.secrets.storage-key-file", "data/secrets.key"))
                .toAbsolutePath().normalize();
        String explicitLegacyKey = environment.getProperty("dirigent.secrets.migration.legacy-key", "");
        String oldCompatibilityKey = environment.getProperty("dirigent.secrets.encryption.key", "");
        String legacyKey = explicitLegacyKey.isBlank() ? oldCompatibilityKey : explicitLegacyKey;
        if (explicitLegacyKey.isBlank() && !oldCompatibilityKey.isBlank()) {
            LOG.warn("DIRIGENT_SECRETS_ENCRYPTION_KEY is set for 3.x-to-4.0 migration compatibility only; normal 4.0 secret storage uses the separate storage-key file. Retain or remove the legacy setting only after migration and rollback needs are resolved.");
        }
        boolean withoutValues = environment.getProperty("dirigent.secrets.migration.without-values", Boolean.class, false);

        try {
            DatabaseUpgradeRecovery.recover(database, keyFile, legacyKey, withoutValues);
        } catch (Exception | Error failure) {
            throw new IllegalStateException("Dirigent 4.0 secret recovery failed; startup is blocked and the pre-upgrade database backup was retained", failure);
        }
    }
}
