package org.davidbohl.dirigent.database.upgrade;

import java.nio.file.Path;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;

/** Runs database-only v3 migration before JPA and scheduling can serve or reconcile deployments. */
public final class DatabaseUpgradeEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 100;
    }

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        String dataSourceUrl = environment.getProperty("spring.datasource.url", "");
        if (!dataSourceUrl.startsWith("jdbc:sqlite:")
                || dataSourceUrl.equals("jdbc:sqlite::memory:")
                || dataSourceUrl.contains("mode=memory")) {
            return;
        }

        String databaseName = dataSourceUrl.substring("jdbc:sqlite:".length());
        if (databaseName.isBlank()) {
            return;
        }
        int queryStart = databaseName.indexOf('?');
        if (queryStart >= 0) {
            databaseName = databaseName.substring(0, queryStart);
        }
        Path database = Path.of(databaseName).toAbsolutePath().normalize();
        Path keyFile = Path.of(environment.getProperty("dirigent.secrets.storage-key-file", "data/secrets.key"))
                .toAbsolutePath().normalize();
        String legacyKey = environment.getProperty("dirigent.secrets.migration.legacy-key",
                environment.getProperty("dirigent.secrets.encryption.key", ""));
        boolean migrateWithoutValues = environment.getProperty(
                "dirigent.secrets.migration.without-values", Boolean.class, false);

        try {
            DatabaseUpgradeMigration.migrate(database, keyFile, false, legacyKey, migrateWithoutValues);
        } catch (Exception | Error failure) {
            throw new IllegalStateException("Dirigent 4.0 database migration failed; normal startup is blocked. "
                    + "Restore the protected pre-upgrade backup and matching 3.x key, or use the explicit "
                    + "dirigent.secrets.migration.without-values option only if intentionally discarding legacy values.", failure);
        }
    }
}
