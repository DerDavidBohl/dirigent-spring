package org.davidbohl.dirigent.database.upgrade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;

import org.davidbohl.dirigent.sercrets.SecretCipher;
import org.davidbohl.dirigent.sercrets.SecretStorageKeyFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DatabaseUpgradeRecoveryTest {

    private static final String OLD_KEY = "0123456789abcdef";

    @TempDir
    Path directory;

    @Test
    void repairsLegacyCiphertextBeforeApplicationStartup() throws Exception {
        Path database = directory.resolve("dirigent.db");
        try (Connection connection = open(database); Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE secret (key TEXT PRIMARY KEY, encrypted_value TEXT, environment_variable TEXT)");
            statement.execute("CREATE TABLE secret_deployments (secret_key TEXT NOT NULL, deployments TEXT)");

            Cipher legacy = Cipher.getInstance("AES");
            legacy.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(OLD_KEY.getBytes(StandardCharsets.UTF_8), "AES"));
            String ciphertext = Base64.getEncoder().encodeToString(
                    legacy.doFinal("media-password".getBytes(StandardCharsets.UTF_8)));

            statement.execute("INSERT INTO secret VALUES ('media-nas-password', '" + ciphertext + "', 'MEDIA_PASSWORD')");
            statement.execute("INSERT INTO secret_deployments VALUES ('media-nas-password', 'arr')");
        }
        Path keyFile = directory.resolve("secrets.key");

        DatabaseUpgradeRecovery.recover(database, keyFile, OLD_KEY, false);

        try (Connection connection = open(database); Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery(
                        "SELECT encrypted_value, value_status FROM secret WHERE key='media-nas-password'")) {
            assertTrue(rows.next());
            assertTrue(rows.getString(1).startsWith("v1:"));
            assertEquals("STORED", rows.getString(2));
            assertEquals("media-password", new SecretCipher(SecretStorageKeyFile.read(keyFile))
                    .decrypt("media-nas-password", rows.getString(1)));
        }
        assertTrue(Files.isRegularFile(database.resolveSibling(database.getFileName() + ".pre-4.0-backup")));
    }

    @Test
    void preservesImageUpdateDataAndPermissionsAfterMigrationCompletes() throws Exception {
        Path database = directory.resolve("restored-updates.db");
        try (Connection connection = open(database); Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE secret (key TEXT PRIMARY KEY, encrypted_value TEXT, "
                    + "environment_variable TEXT, value_status TEXT)");
            statement.execute("CREATE TABLE machine_token (id INTEGER PRIMARY KEY, permissions TEXT NOT NULL)");
            statement.execute("INSERT INTO machine_token VALUES (1, 'updates:read updates:write')");
            statement.execute("CREATE TABLE deployment_update (id BLOB PRIMARY KEY, deployment_name TEXT, "
                    + "service TEXT, image TEXT, is_running BOOLEAN)");
            statement.execute("INSERT INTO deployment_update VALUES (X'01', 'api', 'web', 'example/app:latest', 0)");
        }
        Files.writeString(DatabaseUpgradeMigration.completedMarkerPath(database), "completed");

        DatabaseUpgradeRecovery.recover(database, directory.resolve("secrets.key"), OLD_KEY, false);

        assertTrue(tableExists(database, "deployment_update"));
        assertEquals("updates:read updates:write", tokenPermissions(database));
    }

    @Test
    void preservesModernImageUpdateDataAndPermissionsWithoutCompletionMarker() throws Exception {
        Path database = directory.resolve("modern.db");
        try (Connection connection = open(database); Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE secret (key TEXT PRIMARY KEY, encrypted_value TEXT, value_status TEXT)");
            statement.execute("CREATE TABLE machine_token (id INTEGER PRIMARY KEY, permissions TEXT NOT NULL)");
            statement.execute("INSERT INTO machine_token VALUES (1, 'updates:read updates:write')");
            statement.execute("CREATE TABLE deployment_update (id INTEGER PRIMARY KEY)");
            statement.execute("INSERT INTO deployment_update VALUES (1)");
        }

        DatabaseUpgradeRecovery.recover(database, directory.resolve("modern.key"), null, false);

        assertTrue(tableExists(database, "deployment_update"));
        assertEquals("updates:read updates:write", tokenPermissions(database));
    }

    @Test
    void repairsLegacySecretsWithoutRemovingModernUpdateData() throws Exception {
        Path database = directory.resolve("modern-with-legacy-secret.db");
        Cipher legacy = Cipher.getInstance("AES");
        legacy.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(OLD_KEY.getBytes(StandardCharsets.UTF_8), "AES"));
        String ciphertext = Base64.getEncoder().encodeToString(
                legacy.doFinal("password".getBytes(StandardCharsets.UTF_8)));
        try (Connection connection = open(database); Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE secret (key TEXT PRIMARY KEY, encrypted_value TEXT, value_status TEXT)");
            statement.execute("INSERT INTO secret VALUES ('password', '" + ciphertext + "', NULL)");
            statement.execute("CREATE TABLE machine_token (id INTEGER PRIMARY KEY, permissions TEXT NOT NULL)");
            statement.execute("INSERT INTO machine_token VALUES (1, 'updates:read updates:write')");
            statement.execute("CREATE TABLE deployment_update (id INTEGER PRIMARY KEY)");
            statement.execute("INSERT INTO deployment_update VALUES (1)");
        }
        Path keyFile = directory.resolve("modern.key");

        DatabaseUpgradeRecovery.recover(database, keyFile, OLD_KEY, false);

        assertTrue(tableExists(database, "deployment_update"));
        assertEquals("updates:read updates:write", tokenPermissions(database));
        try (Connection connection = open(database); Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery("SELECT encrypted_value FROM secret WHERE key='password'")) {
            assertTrue(rows.next());
            assertEquals("password", new SecretCipher(SecretStorageKeyFile.read(keyFile))
                    .decrypt("password", rows.getString(1)));
        }
    }

    private Connection open(Path database) throws Exception {
        return DriverManager.getConnection("jdbc:sqlite:" + database);
    }

    private boolean tableExists(Path database, String table) throws Exception {
        try (Connection connection = open(database); var statement = connection.prepareStatement(
                "SELECT 1 FROM sqlite_master WHERE type='table' AND name=?")) {
            statement.setString(1, table);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next();
            }
        }
    }

    private String tokenPermissions(Path database) throws Exception {
        try (Connection connection = open(database); Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery("SELECT permissions FROM machine_token WHERE id=1")) {
            assertTrue(rows.next());
            return rows.getString(1);
        }
    }
}
