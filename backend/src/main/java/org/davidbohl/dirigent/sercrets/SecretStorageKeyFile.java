package org.davidbohl.dirigent.sercrets;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.util.Set;

public final class SecretStorageKeyFile {

    private static final int KEY_BYTES = 32;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final Set<PosixFilePermission> PRIVATE_PERMISSIONS = PosixFilePermissions.fromString("rw-------");

    private SecretStorageKeyFile() {
    }

    public static byte[] read(Path path) throws IOException {
        if (!Files.isRegularFile(path)) {
            throw new IOException("Secret-storage key file is missing or is not a regular file");
        }
        byte[] key = Files.readAllBytes(path);
        if (key.length != KEY_BYTES) {
            throw new IllegalArgumentException("Secret-storage key file must contain exactly 32 bytes");
        }
        return key;
    }

    public static byte[] loadOrCreate(Path path) throws IOException {
        if (Files.exists(path)) {
            return read(path);
        }
        Path parent = path.toAbsolutePath().normalize().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        byte[] key = new byte[KEY_BYTES];
        SECURE_RANDOM.nextBytes(key);
        try {
            try {
                Files.createFile(path, PosixFilePermissions.asFileAttribute(PRIVATE_PERMISSIONS));
            } catch (UnsupportedOperationException exception) {
                Files.createFile(path);
            }
            try (SeekableByteChannel channel = Files.newByteChannel(path, StandardOpenOption.WRITE)) {
                channel.write(ByteBuffer.wrap(key));
            }
            setPrivatePermissions(path);
            return key;
        } catch (FileAlreadyExistsException exception) {
            return read(path);
        } catch (IOException | RuntimeException exception) {
            java.util.Arrays.fill(key, (byte) 0);
            throw exception;
        }
    }

    private static void setPrivatePermissions(Path path) throws IOException {
        try {
            Files.setPosixFilePermissions(path, PRIVATE_PERMISSIONS);
        } catch (UnsupportedOperationException ignored) {
            if (!Files.isReadable(path) || !Files.isWritable(path)) {
                throw new IOException("Secret-storage key file permissions are not usable");
            }
        }
    }
}