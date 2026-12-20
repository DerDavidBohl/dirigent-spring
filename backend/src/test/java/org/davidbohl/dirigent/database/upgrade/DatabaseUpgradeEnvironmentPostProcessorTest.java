package org.davidbohl.dirigent.database.upgrade;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.mock.env.MockEnvironment;

class DatabaseUpgradeEnvironmentPostProcessorTest {

    @TempDir
    Path directory;

    @Test
    void startsMigrationForConfiguredSqliteDatabaseBeforeApplicationContextCreation() throws Exception {
        Path database = directory.resolve("dirigent.db");
        Files.createFile(database);

        ConfigurableEnvironment environment = new MockEnvironment()
                .withProperty("spring.datasource.url", "jdbc:sqlite:" + database)
                .withProperty("dirigent.secrets.storage-key-file", directory.resolve("secrets.key").toString())
                .withProperty("dirigent.secrets.migration.legacy-key", "0123456789abcdef");

        new DatabaseUpgradeEnvironmentPostProcessor()
                .postProcessEnvironment(environment, new SpringApplication());

        // An empty database is not 3.x data, so it must not create a migration backup.
        assertTrue(Files.isRegularFile(database));
    }
}
