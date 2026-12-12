package org.davidbohl.dirigent.system;

public record UpgradeStatus(boolean backupPresent, String backupPath,
        boolean secretVerificationRequired, boolean secretVerificationAcknowledged,
        boolean legacyEncryptionKeyConfigured) {
}
