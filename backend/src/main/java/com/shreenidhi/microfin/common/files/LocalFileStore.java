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
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/** Local filesystem {@link FileStore} implementation for development and tests. */
@Component
@EnableConfigurationProperties(FileStoreProperties.class)
public class LocalFileStore implements FileStore {

    private static final Pattern EXTENSION = Pattern.compile(".*\\.([A-Za-z0-9]{1,8})$");
    private static final HexFormat HEX = HexFormat.of();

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
        String key = buildKey(category, originalName, AppTime.today(clock));
        Path target = resolvePath(key);
        try {
            Files.createDirectories(target.getParent());
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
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
            String sha256 = HEX.formatHex(digest.digest());
            return new StoredFile(key, written, contentType, sha256);
        } catch (FileAlreadyExistsException ex) {
            throw new ConflictException("File key already exists");
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed to store file", ex);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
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
        validateKey(key);
        long exp = clock.instant().plus(ttl).getEpochSecond();
        String sig = linkSignature.sign(key, exp, userId);
        String encodedKey = URLEncoder.encode(key, StandardCharsets.UTF_8);
        return URI.create("/api/files/view?key=" + encodedKey + "&exp=" + exp + "&sig=" + sig);
    }

    /** Verifies an HMAC signature and expiry produced by {@link #viewLink(String, Duration, long)}. */
    public boolean verifySignature(String key, long exp, long userId, String sig) {
        return linkSignature.verify(key, exp, userId, sig) && clock.instant().getEpochSecond() <= exp;
    }

    private static String buildKey(FileCategory category, String originalName, LocalDate today) {
        String ext = extractExtension(originalName);
        String key = "%s/%04d/%02d/%s%s".formatted(
            category.folderName(),
            today.getYear(),
            today.getMonthValue(),
            UUID.randomUUID(),
            ext);
        validateKey(key);
        return key;
    }

    private static String extractExtension(String originalName) {
        if (originalName == null) {
            return "";
        }
        Matcher matcher = EXTENSION.matcher(originalName.trim());
        if (!matcher.matches()) {
            return "";
        }
        return "." + matcher.group(1).toLowerCase(Locale.ROOT);
    }

    private Path resolvePath(String key) {
        validateKey(key);
        Path resolved = baseDir.resolve(key).normalize();
        if (!resolved.startsWith(baseDir)) {
            throw new IllegalArgumentException("Invalid file key path");
        }
        return resolved;
    }

    private static void validateKey(String key) {
        if (key == null || !LinkSignature.VALID_KEY.matcher(key).matches()) {
            throw new IllegalArgumentException("Invalid file key format");
        }
    }
}
