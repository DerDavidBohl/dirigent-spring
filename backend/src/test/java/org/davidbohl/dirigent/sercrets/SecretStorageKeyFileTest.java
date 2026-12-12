package org.davidbohl.dirigent.sercrets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SecretStorageKeyFileTest {

    @TempDir
    Path directory;

    @Test
    void createsAndReusesARestrictive256BitKeyFile() throws Exception {
        Path keyFile = directory.resolve("secrets.key");

        byte[] first = SecretStorageKeyFile.loadOrCreate(keyFile);
        byte[] second = SecretStorageKeyFile.loadOrCreate(keyFile);

        assertEquals(32, first.length);
        assertTrue(java.util.Arrays.equals(first, second));
        assertEquals(PosixFilePermissions.fromString("rw-------"), Files.getPosixFilePermissions(keyFile));
    }

    @Test
    void rejectsFilesThatDoNotContainExactly32Bytes() throws Exception {
        Path keyFile = directory.resolve("invalid.key");
        Files.write(keyFile, new byte[16]);

        assertThrows(IllegalArgumentException.class, () -> SecretStorageKeyFile.read(keyFile));
    }
}