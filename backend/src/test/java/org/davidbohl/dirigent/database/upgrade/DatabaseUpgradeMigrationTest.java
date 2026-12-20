package org.davidbohl.dirigent.database.upgrade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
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

class DatabaseUpgradeMigrationTest {

    private static final String OLD_KEY = "0123456789abcdef";

    @TempDir
    Path directory;

    @Test
    void preservesModernPermissionsAndUpdatesOnRestartWithoutCompletionMarker() throws Exception {
        Path database = directory.resolve("fresh.db");
        Path keyFile = directory.resolve("fresh.key");
        DatabaseUpgradeMigration.migrate(database, keyFile, false, null, false);

        try (Connection connection = open(database); Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE secret (key TEXT PRIMARY KEY, encrypted_value TEXT, value_status TEXT)");
            statement.execute("CREATE TABLE machine_token (id INTEGER PRIMARY KEY, permissions TEXT NOT NULL)");
            statement.execute("INSERT INTO machine_token VALUES (1, 'deployments:read updates:read updates:write')");
            statement.execute("CREATE TABLE deployment_update (id INTEGER PRIMARY KEY)");
            statement.execute("INSERT INTO deployment_update VALUES (1)");
        }

        DatabaseUpgradeMigration.migrate(database, keyFile, false, null, false);
        DatabaseUpgradeMigration.migrate(database, keyFile, false, null, false);

        assertEquals("deployments:read updates:read updates:write", tokenPermissions(database, 1));
        assertEquals(1, countRows(database, "deployment_update"));
        assertFalse(Files.exists(DatabaseUpgradeMigration.backupPath(database)));
    }

    @Test
    void backsUpBeforeMigratingSecretsTokensAndUpdateRows() throws Exception {
        Path database = createLegacyDatabase();
        Path keyFile = directory.resolve("secrets.key");

        DatabaseUpgradeMigration.migrate(database, keyFile, false, OLD_KEY, false);

        assertTrue(Files.isRegularFile(DatabaseUpgradeMigration.backupPath(database)));
        assertTrue(Files.isRegularFile(keyFile));
        assertEquals("deployments:read", tokenPermissions(database, 1));
        assertEquals("", tokenPermissions(database, 2));
        assertEquals("hash-update-only", tokenHash(database, 2));
        assertFalse(tableExists(database, "deployment_update"));
        try (Connection connection = open(database); Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery("SELECT encrypted_value FROM secret WHERE key='database-password'")) {
            assertTrue(rows.next());
            String encrypted = rows.getString(1);
            assertTrue(encrypted.startsWith("v1:"));
            assertEquals("db-password", new SecretCipher(SecretStorageKeyFile.read(keyFile))
                    .decrypt("database-password", encrypted));
        }
        assertEquals(1, countRows(database, "secret_deployments"));
    }

    @Test
    void failsClosedForMissingLegacyKeyAfterRetainingBackupWithoutMutatingData() throws Exception {
        Path database = createLegacyDatabase();
        String oldCiphertext = secretCiphertext(database);

        assertThrows(IllegalStateException.class,
                () -> DatabaseUpgradeMigration.migrate(database, directory.resolve("secrets.key"), false, null, false));

        assertTrue(Files.isRegularFile(DatabaseUpgradeMigration.backupPath(database)));
        assertEquals("deployments:read updates:read", tokenPermissions(database, 1));
        assertEquals(oldCiphertext, secretCiphertext(database));
    }

    @Test
    void migrationWithoutValuesPreservesSecretIdentityAndAssociations() throws Exception {
        Path database = createLegacyDatabase();
        Path keyFile = directory.resolve("secrets.key");

        DatabaseUpgradeMigration.migrate(database, keyFile, false, null, true);

        assertTrue(Files.isRegularFile(DatabaseUpgradeMigration.backupPath(database)));
        assertTrue(Files.isRegularFile(keyFile));
        try (Connection connection = open(database); Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery("SELECT key, environment_variable, encrypted_value "
                        + "FROM secret WHERE key='database-password'")) {
            assertTrue(rows.next());
            assertEquals("database-password", rows.getString(1));
            assertEquals("DB_PASSWORD", rows.getString(2));
            assertNull(rows.getString(3));
        }
        assertEquals(1, countRows(database, "secret_deployments"));
    }

    @Test
    void migratesSecretTableWhenMachineTokenTableIsAbsentAndRepairsCompletedMarker() throws Exception {
        Path database = directory.resolve("secret-only.db");
        try (Connection connection = open(database); Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE secret (key TEXT PRIMARY KEY, encrypted_value TEXT, environment_variable TEXT)");
            statement.execute("INSERT INTO secret VALUES ('database-password', '" + secretCiphertext() + "', 'DB_PASSWORD')");
            statement.execute("CREATE TABLE secret_deployments (secret_key TEXT NOT NULL, deployments TEXT)");
            statement.execute("INSERT INTO secret_deployments VALUES ('database-password', 'api')");
        }
        Files.writeString(DatabaseUpgradeMigration.completedMarkerPath(database), "completed");
        Path keyFile = directory.resolve("secret-only.key");

        DatabaseUpgradeRecovery.recover(database, keyFile, OLD_KEY, false);

        try (Connection connection = open(database); Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery("SELECT encrypted_value, value_status FROM secret WHERE key='database-password'")) {
            assertTrue(rows.next());
            assertTrue(rows.getString(1).startsWith("v1:"));
            assertEquals("STORED", rows.getString(2));
        }
        assertTrue(Files.isRegularFile(DatabaseUpgradeMigration.backupPath(database)));
    }

    private Path createLegacyDatabase() throws Exception {
        Path database = directory.resolve("dirigent.db");
        try (Connection connection = open(database); Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE machine_token (id INTEGER PRIMARY KEY, name TEXT NOT NULL, "
                    + "token_hash TEXT NOT NULL, permissions TEXT NOT NULL, created_by TEXT NOT NULL, "
                    + "created_at TEXT NOT NULL, expires_at TEXT, revoked_at TEXT, last_used_at TEXT)");
            statement.execute("INSERT INTO machine_token VALUES "
                    + "(1, 'reader', 'hash-reader', 'deployments:read updates:read', 'operator', '2026-01-01', "
                    + "'2027-01-01', NULL, '2026-03-01')");
            statement.execute("INSERT INTO machine_token VALUES "
                    + "(2, 'updates-only', 'hash-update-only', 'updates:read updates:write', 'operator', "
                    + "'2026-01-02', '2027-01-02', '2026-02-01', NULL)");
            statement.execute("CREATE TABLE secret (key TEXT PRIMARY KEY, encrypted_value TEXT, "
                    + "environment_variable TEXT)");
            statement.execute("INSERT INTO secret VALUES ('database-password', '" + secretCiphertext() + "', "
                    + "'DB_PASSWORD')");
            statement.execute("CREATE TABLE secret_deployments (secret_key TEXT NOT NULL, deployments TEXT)");
            statement.execute("INSERT INTO secret_deployments VALUES ('database-password', 'api')");
            statement.execute("CREATE TABLE deployment_update (id BLOB PRIMARY KEY, deployment_name TEXT, "
                    + "service TEXT, image TEXT, is_running BOOLEAN)");
            statement.execute("INSERT INTO deployment_update VALUES (X'01', 'api', 'web', 'example/app:latest', 0)");
        }
        return database;
    }

    private String secretCiphertext() throws Exception {
        Cipher cipher = Cipher.getInstance("AES");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(OLD_KEY.getBytes(StandardCharsets.UTF_8), "AES"));
        return Base64.getEncoder().encodeToString(cipher.doFinal("db-password".getBytes(StandardCharsets.UTF_8)));
    }

    private String secretCiphertext(Path database) throws Exception {
        try (Connection connection = open(database); Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery("SELECT encrypted_value FROM secret WHERE key='database-password'")) {
            assertTrue(rows.next());
            return rows.getString(1);
        }
    }

    private String tokenPermissions(Path database, int id) throws Exception {
        try (Connection connection = open(database); Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery("SELECT permissions FROM machine_token WHERE id=" + id)) {
            assertTrue(rows.next());
            return rows.getString(1);
        }
    }

    private String tokenHash(Path database, int id) throws Exception {
        try (Connection connection = open(database); Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery("SELECT token_hash FROM machine_token WHERE id=" + id)) {
            assertTrue(rows.next());
            return rows.getString(1);
        }
    }

    private int countRows(Path database, String table) throws Exception {
        try (Connection connection = open(database); Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery("SELECT COUNT(*) FROM " + table)) {
            assertTrue(rows.next());
            return rows.getInt(1);
        }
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

    private Connection open(Path database) throws Exception {
        return DriverManager.getConnection("jdbc:sqlite:" + database);
    }
}