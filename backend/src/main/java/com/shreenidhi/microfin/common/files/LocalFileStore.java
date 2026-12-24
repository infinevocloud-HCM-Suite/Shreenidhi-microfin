package com.shreenidhi.microfin.common.files;

import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.time.AppTime;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/** Local filesystem {@link FileStore} implementation for development and tests. */
@Component
@ConditionalOnProperty(name = "app.files.store", havingValue = "local", matchIfMissing = true)
@EnableConfigurationProperties(FileStoreProperties.class)
public class LocalFileStore implements FileStore {

    private final Path baseDir;
    private final LinkSignature linkSignature;
    private final Clock clock;

    @Autowired
    public LocalFileStore(FileStoreProperties properties, Clock clock, LinkSignature linkSignature) {
        this.baseDir = properties.getDir().toAbsolutePath().normalize();
        this.clock = clock;
        this.linkSignature = linkSignature;
    }

    public LocalFileStore(FileStoreProperties properties, Environment environment, Clock clock) {
        this(properties, clock, LinkSignature.fromProperties(properties, environment));
    }

    @Override
    public StoredFile put(
        FileCategory category,
        String originalName,
        String contentType,
        InputStream in,
        long size
    ) {
        String key = FileStoreSupport.buildKey(category, originalName, AppTime.today(clock));
        Path target = resolvePath(key);
        try {
            Files.createDirectories(target.getParent());
            var digest = FileStoreSupport.sha256Digest();
            long written = 0L;
            try (OutputStream out = Files.newOutputStream(target, StandardOpenOption.CREATE_NEW)) {
                byte[] buffer = new byte[8192];
                int read;
                while ((read = in.read(buffer)) != -1) {
                    out.write(buffer, 0, read);
                    digest.update(buffer, 0, read);
                    written += read;
                }
            }
            return new StoredFile(key, written, contentType, FileStoreSupport.hex(digest));
        } catch (FileAlreadyExistsException ex) {
            throw new ConflictException("File key already exists");
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed to store file", ex);
        }
    }

    @Override
    public InputStream get(String key) {
        Path path = resolvePath(key);
        if (!Files.isRegularFile(path)) {
            throw new NotFoundException("File", key);
        }
        try {
            return Files.newInputStream(path, StandardOpenOption.READ);
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed to read file", ex);
        }
    }

    @Override
    public Optional<Long> size(String key) {
        Path path = resolvePath(key);
        if (!Files.isRegularFile(path)) {
            return Optional.empty();
        }
        try {
            return Optional.of(Files.size(path));
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed to read file size", ex);
        }
    }

    @Override
    public boolean exists(String key) {
        return Files.isRegularFile(resolvePath(key));
    }

    @Override
    public void delete(String key) {
        Path path = resolvePath(key);
        try {
            Files.deleteIfExists(path);
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed to delete file", ex);
        }
    }

    @Override
    public URI viewLink(String key, Duration ttl, long userId) {
        return FileStoreSupport.viewLink(linkSignature, clock, key, ttl, userId);
    }

    /** Verifies an HMAC signature and expiry produced by {@link #viewLink(String, Duration, long)}. */
    public boolean verifySignature(String key, long exp, long userId, String sig) {
        return linkSignature.verify(key, exp, userId, sig) && clock.instant().getEpochSecond() <= exp;
    }

    private Path resolvePath(String key) {
        FileStoreSupport.validateKey(key);
        Path resolved = baseDir.resolve(key).normalize();
        if (!resolved.startsWith(baseDir)) {
            throw new IllegalArgumentException("Invalid file key path");
        }
        return resolved;
    }
}
