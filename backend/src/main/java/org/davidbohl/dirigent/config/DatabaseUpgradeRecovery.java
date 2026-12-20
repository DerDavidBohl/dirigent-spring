package org.davidbohl.dirigent.config;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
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

/** Startup recovery for legacy 3.x secret ciphertext left by an earlier 4.0 migration attempt. */
public final class DatabaseUpgradeRecovery {

    private DatabaseUpgradeRecovery() {
    }

    public static void recover(Path database, Path keyFile, String legacyKey,
            boolean migrateWithoutValues) throws Exception {
        database = database.toAbsolutePath().normalize();
        keyFile = keyFile.toAbsolutePath().normalize();
        if (!Files.isRegularFile(database)) {
            return;
        }

        boolean hasLegacy;
        boolean needsUpgradeCleanup;
        boolean migrationCompleted = Files.exists(DatabaseUpgradeMigration.completedMarkerPath(database));
        try (Connection connection = open(database); Statement statement = connection.createStatement()) {
            hasLegacy = false;
            needsUpgradeCleanup = false;

            try (ResultSet table = statement.executeQuery(
                    "SELECT 1 FROM sqlite_master WHERE type='table' AND name='secret'")) {
                if (table.next()) {
                    try (ResultSet rows = statement.executeQuery(
                            "SELECT 1 FROM secret WHERE encrypted_value IS NOT NULL AND encrypted_value NOT LIKE 'v1:%' LIMIT 1")) {
                        hasLegacy = rows.next();
                    }
                }
            }

            if (!migrationCompleted && !DatabaseUpgradeMigration.hasCurrentSecretSchema(connection)) {
                try (ResultSet table = statement.executeQuery(
                        "SELECT 1 FROM sqlite_master WHERE type='table' AND name='deployment_update'")) {
                    needsUpgradeCleanup = table.next();
                }
                if (tableExists(connection, "machine_token")) {
                    try (ResultSet rows = statement.executeQuery(
                            "SELECT 1 FROM machine_token WHERE permissions LIKE '%updates:read%' OR permissions LIKE '%updates:write%' LIMIT 1")) {
                        needsUpgradeCleanup |= rows.next();
                    }
                }
            }
        }
        if (!hasLegacy && !needsUpgradeCleanup) {
            return;
        }

        Path backup = database.resolveSibling(database.getFileName() + ".pre-4.0-backup");
        if (!Files.isRegularFile(backup)) {
            Files.copy(database, backup, StandardCopyOption.COPY_ATTRIBUTES);
        }

        byte[] newKey = Files.exists(keyFile)
                ? SecretStorageKeyFile.read(keyFile)
                : SecretStorageKeyFile.loadOrCreate(keyFile);
        SecretCipher newCipher = new SecretCipher(newKey);

        try (Connection connection = open(database); Statement statement = connection.createStatement()) {
            connection.setAutoCommit(false);

            if (needsUpgradeCleanup && tableExists(connection, "machine_token")) {
                List<Integer> ids = new ArrayList<>();
                try (ResultSet rows = statement.executeQuery("SELECT id FROM machine_token")) {
                    while (rows.next()) {
                        ids.add(rows.getInt("id"));
                    }
                }
                for (Integer id : ids) {
                    String permissions;
                    try (var select = connection.prepareStatement("SELECT permissions FROM machine_token WHERE id=?")) {
                        select.setInt(1, id);
                        try (ResultSet rows = select.executeQuery()) {
                            if (!rows.next()) continue;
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

            ensureValueStatusColumn(connection);

            List<String> identifiers = new ArrayList<>();
            try (ResultSet rows = statement.executeQuery("SELECT key FROM secret")) {
                while (rows.next()) identifiers.add(rows.getString(1));
            }

            for (String identifier : identifiers) {
                String ciphertext;
                try (var select = connection.prepareStatement("SELECT encrypted_value FROM secret WHERE key=?")) {
                    select.setString(1, identifier);
                    try (ResultSet rows = select.executeQuery()) {
                        if (!rows.next()) continue;
                        ciphertext = rows.getString(1);
                    }
                }

                String migrated;
                String status;
                if (ciphertext == null) {
                    migrated = null;
                    status = "MISSING";
                } else if (ciphertext.startsWith("v1:")) {
                    newCipher.decrypt(identifier, ciphertext);
                    migrated = ciphertext;
                    status = "STORED";
                } else if (migrateWithoutValues) {
                    migrated = null;
                    status = "MISSING";
                } else {
                    if (legacyKey == null || legacyKey.isBlank()) {
                        throw new IllegalStateException("The 3.x secret encryption key is missing. Set DIRIGENT_SECRETS_MIGRATION_LEGACY_KEY or DIRIGENT_SECRETS_ENCRYPTION_KEY, or enable DIRIGENT_SECRETS_MIGRATION_WITHOUT_VALUES.");
                    }
                    if (legacyKey.length() != 16) {
                        throw new IllegalStateException("The 3.x secret encryption key must contain exactly 16 characters");
                    }
                    try {
                        Cipher legacy = Cipher.getInstance("AES");
                        legacy.init(Cipher.DECRYPT_MODE,
                                new SecretKeySpec(legacyKey.getBytes(StandardCharsets.UTF_8), "AES"));
                        byte[] plaintext = legacy.doFinal(Base64.getDecoder().decode(ciphertext));
                        migrated = newCipher.encrypt(identifier, new String(plaintext, StandardCharsets.UTF_8));
                        status = "STORED";
                    } catch (Exception failure) {
                        throw new IllegalStateException("Could not decrypt a 3.x secret. Restore the matching 3.x database key and retry.", failure);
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

            if (needsUpgradeCleanup) {
                statement.execute("DROP TABLE IF EXISTS deployment_update");
            }
            connection.commit();
        } catch (Exception | Error failure) {
            Files.copy(backup, database, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
            throw failure;
        }
    }

    private static void ensureValueStatusColumn(Connection connection) throws Exception {
        boolean exists = false;
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery("PRAGMA table_info(secret)")) {
            while (rows.next()) {
                if ("value_status".equals(rows.getString("name"))) exists = true;
            }
        }
        if (!exists) {
            try (Statement statement = connection.createStatement()) {
                statement.execute("ALTER TABLE secret ADD COLUMN value_status TEXT");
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
}
