package com.aianik.anik.ai.persistence.security;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.util.HexFormat;

/**
 * The one secret of this installation. It comes from ANIK_AI_SECRET, or is created once and
 * kept in the data directory. Every use gets its own key derived from it.
 */
@Slf4j
@Component
public class ServerSecrets {

    private static final int MIN_LENGTH = 32;

    private final String configured;
    private final Path dataDir;
    private String secret;

    public ServerSecrets(@Value("${anik-ai.security.secret:}") String configured,
                         @Value("${anik-ai.data-dir:./data}") String dataDir) {
        this.configured = configured;
        this.dataDir = Path.of(dataDir);
    }

    @PostConstruct
    void load() throws IOException {
        if (configured != null && !configured.isBlank()) {
            if (configured.length() < MIN_LENGTH) {
                throw new IllegalStateException("ANIK_AI_SECRET needs at least " + MIN_LENGTH + " characters");
            }
            secret = configured;
            return;
        }
        Path file = dataDir.resolve("secret.key");
        if (!Files.exists(file)) {
            byte[] random = new byte[32];
            new SecureRandom().nextBytes(random);
            try {
                writePrivate(file, HexFormat.of().formatHex(random));
                log.info("Created the server secret in {}", file.toAbsolutePath());
            } catch (FileAlreadyExistsException ignored) {
                // another process was faster, its secret is read below
            }
        }
        secret = Files.readString(file).trim();
        if (secret.length() < MIN_LENGTH) {
            throw new IllegalStateException(file + " is damaged. Restore it from a backup.");
        }
    }

    public Path dataDir() {
        return dataDir;
    }

    /** 32 bytes for one purpose, for example "login". */
    public byte[] key(String purpose) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return mac.doFinal(purpose.getBytes(StandardCharsets.UTF_8));
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Creates a file only the server's own user can read. */
    public static void writePrivate(Path file, String text) throws IOException {
        if (file.toAbsolutePath().getParent() != null) {
            Files.createDirectories(file.toAbsolutePath().getParent());
        }
        if (Files.getFileStore(file.toAbsolutePath().getParent()).supportsFileAttributeView("posix")) {
            Files.createFile(file, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
            Files.writeString(file, text);
        } else {
            Files.writeString(file, text, StandardOpenOption.CREATE_NEW);
        }
    }
}
