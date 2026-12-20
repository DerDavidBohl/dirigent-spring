package org.davidbohl.dirigent.config;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;

import org.davidbohl.dirigent.sercrets.SecretCipher;
import org.davidbohl.dirigent.sercrets.SecretStorageKeyFile;

/** Performs the one-time, stopped-server database migration from the 3.x storage format. */
public final class DatabaseUpgradeMigration {

    private DatabaseUpgradeMigration() {
    }

    public static Path backupPath(Path database) {
        return database.toAbsolutePath().normalize().resolveSibling(database.getFileName() + ".pre-4.0-backup");
    }

    public static Path inProgressMarkerPath(Path database) {
        return database.toAbsolutePath().normalize().resolveSibling(database.getFileName() + ".4.0-migration-in-progress");
    }

    public static Path completedMarkerPath(Path database) {
        return database.toAbsolutePath().normalize().resolveSibling(database.getFileName() + ".4.0-migration-complete");
    }

    public static Path legacySecretsVerificationAcknowledgedMarkerPath(Path database) {
        return database.toAbsolutePath().normalize().resolveSibling(database.getFileName() + ".4.0-legacy-secrets-verification-acknowledged");
    }

    public static void migrate(Path database, Path keyFile, boolean freshInstall,
            String legacyEncryptionKey, boolean migrateWithoutValues) throws Exception {
        database = database.toAbsolutePath().normalize();
        keyFile = keyFile.toAbsolutePath().normalize();
        if (!Files.isRegularFile(database)) {
            return;
        }

        Path backup = backupPath(database);
        Path marker = inProgressMarkerPath(database);
        Path completed = completedMarkerPath(database);

        if (Files.exists(marker)) {
            restoreBackup(database, backup, marker);
        }

        if (Files.exists(completed)) {
            return;
        }

        if (!needsMigration(database)) {
            try {
                Files.writeString(completed, "completed", StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
            } catch (Exception e) {
                // Ignore failures to write the completed marker; it may already exist.
            }
            return;
        }

        if (!Files.exists(backup)) {
            Files.copy(database, backup, StandardCopyOption.COPY_ATTRIBUTES);
        }
        if (!Files.isRegularFile(backup)) {
            throw new IllegalStateException("Could not create the protected pre-upgrade database backup: " + backup);
        }

        try {
            Files.writeString(marker, "incomplete", StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
            byte[] newKey;
            if (Files.exists(keyFile)) {
                newKey = SecretStorageKeyFile.read(keyFile);
            } else {
                newKey = SecretStorageKeyFile.loadOrCreate(keyFile);
            }

            try (Connection connection = open(database); Statement statement = connection.createStatement()) {
                connection.setAutoCommit(false);

                migrateMachineTokens(connection);
                ensureValueStatusColumn(connection);
                migrateSecrets(connection, legacyEncryptionKey, migrateWithoutValues, newKey);

                statement.execute("DROP TABLE IF EXISTS deployment_update");
                connection.commit();
            }

            Files.deleteIfExists(marker);
            try {
                Files.writeString(completed, "completed", StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
            } catch (Exception e) {
                // Ignore failures to write the completed marker; it may already exist.
            }
        } catch (Exception | Error failure) {
            try {
                restoreBackup(database, backup, marker);
            } catch (Exception restoreFailure) {
                failure.addSuppressed(restoreFailure);
            }
            if (failure instanceof Exception exception) {
                throw exception;
            }
            throw failure;
        }
    }

    public static void rotateStorageKey(Path database, Path oldKeyFile, Path newKeyFile) throws Exception {
        if (!Files.isRegularFile(database)) {
            throw new IllegalStateException("Database file is missing: " + database);
        }
        if (Files.exists(newKeyFile) && !Files.isRegularFile(newKeyFile)) {
            throw new IllegalStateException("The replacement secret-storage key must be a regular file");
        }

        byte[] oldKey = SecretStorageKeyFile.read(oldKeyFile);
        byte[] newKey = Files.exists(newKeyFile)
                ? SecretStorageKeyFile.read(newKeyFile)
                : SecretStorageKeyFile.loadOrCreate(newKeyFile);

        Path rotationBackup = database.toAbsolutePath().normalize()
                .resolveSibling(database.getFileName() + ".pre-secret-key-rotation-backup");
        Files.copy(database, rotationBackup, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);

        try (Connection connection = open(database); Statement statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            List<String> identifiers = new ArrayList<>();
            try (ResultSet rows = statement.executeQuery("SELECT key FROM secret")) {
                while (rows.next()) {
                    identifiers.add(rows.getString(1));
                }
            }
            SecretCipher oldCipher = new SecretCipher(oldKey);
            SecretCipher newCipher = new SecretCipher(newKey);
            for (String identifier : identifiers) {
                String ciphertext;
                try (var select = connection.prepareStatement("SELECT encrypted_value FROM secret WHERE key=?")) {
                    select.setString(1, identifier);
                    try (ResultSet rows = select.executeQuery()) {
                        if (!rows.next()) {
                            continue;
                        }
                        ciphertext = rows.getString(1);
                    }
                }
                if (ciphertext == null) {
                    continue;
                }
                String plaintext = oldCipher.decrypt(identifier, ciphertext);
                String reencrypted = newCipher.encrypt(identifier, plaintext);
                try (var update = connection.prepareStatement("UPDATE secret SET encrypted_value=? WHERE key=?")) {
                    update.setString(1, reencrypted);
                    update.setString(2, identifier);
                    update.executeUpdate();
                }
            }
            connection.commit();
        } catch (Exception | Error failure) {
            Files.copy(rotationBackup, database, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
            throw failure;
        }
    }

    private static boolean needsMigration(Connection connection) throws Exception {
        if (hasCurrentSecretSchema(connection)) {
            return false;
        }
        try (Statement statement = connection.createStatement();
                ResultSet result = statement.executeQuery(
                        "SELECT 1 FROM sqlite_master WHERE type='table' AND name='machine_token'")) {
            return result.next();
        }
    }

    static boolean hasCurrentSecretSchema(Connection connection) throws Exception {
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery("PRAGMA table_info(secret)")) {
            while (rows.next()) {
                if ("value_status".equals(rows.getString("name"))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean needsMigration(Path database) throws Exception {
        try (Connection connection = open(database)) {
            return needsMigration(connection);
        }
    }

    private static void migrateMachineTokens(Connection connection) throws Exception {
        List<Integer> ids = new ArrayList<>();
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery("SELECT id FROM machine_token")) {
            while (rows.next()) {
                ids.add(rows.getInt("id"));
            }
        }
        for (Integer id : ids) {
            String permissions;
            try (var select = connection.prepareStatement("SELECT permissions FROM machine_token WHERE id=?")) {
                select.setInt(1, id);
                try (ResultSet rows = select.executeQuery()) {
                    if (!rows.next()) {
                        continue;
                    }
                    permissions = rows.getString(1);
                }
            }
            List<String> retained = new ArrayList<>();
            if (permissions != null) {
                for (String permission : permissions.trim().split("\\s+")) {
                    if (!permission.isEmpty() && !permission.equals("updates:read")
                            && !permission.equals("updates:write")) {
                        retained.add(permission);
                    }
                }
            }
            try (var update = connection.prepareStatement("UPDATE machine_token SET permissions=? WHERE id=?")) {
                update.setString(1, String.join(" ", retained));
                update.setInt(2, id);
                update.executeUpdate();
            }
        }
    }

    private static void ensureValueStatusColumn(Connection connection) throws Exception {
        boolean exists = false;
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery("PRAGMA table_info(secret)")) {
            while (rows.next()) {
                if ("value_status".equals(rows.getString("name"))) {
                    exists = true;
                }
            }
        }
        if (!exists) {
            try (Statement statement = connection.createStatement()) {
                statement.execute("ALTER TABLE secret ADD COLUMN value_status TEXT");
            }
        }
    }

    private static void migrateSecrets(Connection connection, String legacyEncryptionKey,
            boolean migrateWithoutValues, byte[] newKey) throws Exception {
        if (!tableExists(connection, "secret")) {
            return;
        }
        SecretCipher cipher = new SecretCipher(newKey);

        List<String> identifiers = new ArrayList<>();
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery("SELECT key FROM secret")) {
            while (rows.next()) {
                identifiers.add(rows.getString(1));
            }
        }

        for (String identifier : identifiers) {
            String encryptedValue;
            try (var select = connection.prepareStatement("SELECT encrypted_value FROM secret WHERE key=?")) {
                select.setString(1, identifier);
                try (ResultSet rows = select.executeQuery()) {
                    if (!rows.next()) {
                        continue;
                    }
                    encryptedValue = rows.getString(1);
                }
            }

            String migrated;
            String status;
            if (encryptedValue == null) {
                migrated = null;
                status = "MISSING";
            } else if (migrateWithoutValues) {
                migrated = null;
                status = "MISSING";
            } else if (encryptedValue.startsWith("v1:")) {
                // A retry can encounter an already migrated value after a crash.
                try {
                    cipher.decrypt(identifier, encryptedValue);
                    migrated = encryptedValue;
                    status = "STORED";
                } catch (Exception failure) {
                    throw new IllegalStateException("Secret ciphertext is invalid after migration; restore the matching database backup and key", failure);
                }
            } else {
                if (legacyEncryptionKey == null || legacyEncryptionKey.isBlank()) {
                    throw new IllegalStateException("The 3.x secret encryption key is missing. Restore DIRIGENT_SECRETS_MIGRATION_LEGACY_KEY or enable DIRIGENT_SECRETS_MIGRATION_WITHOUT_VALUES for a one-time discard of legacy values.");
                }
                if (legacyEncryptionKey.length() != 16) {
                    throw new IllegalStateException("The 3.x secret encryption key must contain exactly 16 characters");
                }
                try {
                    Cipher legacy = Cipher.getInstance("AES");
                    legacy.init(Cipher.DECRYPT_MODE,
                            new SecretKeySpec(legacyEncryptionKey.getBytes(StandardCharsets.UTF_8), "AES"));
                    byte[] plaintext = legacy.doFinal(Base64.getDecoder().decode(encryptedValue));
                    migrated = cipher.encrypt(identifier, new String(plaintext, StandardCharsets.UTF_8));
                    status = "STORED";
                } catch (Exception failure) {
                    throw new IllegalStateException("Could not decrypt a 3.x secret. Restore the matching backup and key; startup did not discard or replace values. Enable migration-without-values only to intentionally discard them.", failure);
                }
            }

            try (var update = connection.prepareStatement(
                    "UPDATE secret SET encrypted_value=?, value_status=? WHERE key=?")) {
                update.setString(1, migrated);
                update.setString(2, status);
                update.setString(3, identifier);
                update.executeUpdate();
            }
        }
    }

    private static boolean tableExists(Connection connection, String table) throws Exception {
        try (var select = connection.prepareStatement(
                "SELECT 1 FROM sqlite_master WHERE type='table' AND name=?")) {
            select.setString(1, table);
            try (ResultSet rows = select.executeQuery()) {
                return rows.next();
            }
        }
    }

    private static Connection open(Path database) throws Exception {
        return DriverManager.getConnection("jdbc:sqlite:" + database);
    }

    private static void restoreBackup(Path database, Path backup, Path marker) throws Exception {
        if (!Files.isRegularFile(backup)) {
            throw new IllegalStateException("A migration interruption was detected, but the pre-upgrade backup is missing: " + backup);
        }
        Files.copy(backup, database, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
        Files.deleteIfExists(marker);
    }
}
