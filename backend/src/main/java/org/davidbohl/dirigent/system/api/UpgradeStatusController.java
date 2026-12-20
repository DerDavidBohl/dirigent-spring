package org.davidbohl.dirigent.system.api;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

import org.davidbohl.dirigent.database.upgrade.DatabaseUpgradeMigration;
import org.davidbohl.dirigent.system.UpgradeStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.annotation.Secured;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/system-information")
public class UpgradeStatusController {

    private final Path database;
    private final boolean legacyEncryptionKeyConfigured;

    public UpgradeStatusController(@Value("${spring.datasource.url:}") String dataSourceUrl,
            @Value("${dirigent.secrets.encryption.key:}") String legacyEncryptionKey) {
        this.legacyEncryptionKeyConfigured = legacyEncryptionKey != null && !legacyEncryptionKey.isBlank();
        if (dataSourceUrl.startsWith("jdbc:sqlite:")) {
            this.database = Path.of(dataSourceUrl.substring("jdbc:sqlite:".length())).toAbsolutePath().normalize();
        } else {
            this.database = null;
        }
    }

    @GetMapping("/upgrade-status")
    @Secured({"ROLE_ADMIN", "SCOPE_system:read"})
    public UpgradeStatus get() {
        if (database == null) {
            return new UpgradeStatus(false, "", false, false, legacyEncryptionKeyConfigured);
        }
        Path backup = DatabaseUpgradeMigration.backupPath(database);
        boolean backupPresent = Files.isRegularFile(backup);
        Path acknowledged = DatabaseUpgradeMigration.legacySecretsVerificationAcknowledgedMarkerPath(database);
        boolean acknowledgedStatus = Files.isRegularFile(acknowledged);
        return new UpgradeStatus(backupPresent,
                backupPresent ? backup.toString() : "",
                backupPresent && !acknowledgedStatus,
                acknowledgedStatus,
                legacyEncryptionKeyConfigured);
    }

    @PostMapping("/upgrade-status/acknowledge-secret-verification")
    @Secured({"ROLE_ADMIN", "SCOPE_system:write"})
    public void acknowledgeSecretVerification() throws Exception {
        if (database == null) {
            return;
        }
        Files.writeString(DatabaseUpgradeMigration.legacySecretsVerificationAcknowledgedMarkerPath(database),
                "acknowledged", StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
    }
}
