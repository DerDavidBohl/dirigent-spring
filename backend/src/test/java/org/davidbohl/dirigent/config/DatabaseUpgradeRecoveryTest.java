package org.davidbohl.dirigent.config;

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

    private Connection open(Path database) throws Exception {
        return DriverManager.getConnection("jdbc:sqlite:" + database);
    }
}
