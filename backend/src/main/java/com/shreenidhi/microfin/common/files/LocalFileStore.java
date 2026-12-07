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
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

/** Local filesystem {@link FileStore} implementation for development and tests. */
@Component
@EnableConfigurationProperties(FileStoreProperties.class)
public class LocalFileStore implements FileStore {

    private static final Logger log = LoggerFactory.getLogger(LocalFileStore.class);
    private static final String DEV_FALLBACK_KEY = "dev-only-file-signing-key-min-32-bytes";
    private static final int MIN_SIGNING_KEY_CHARS = 32;
    private static final Pattern VALID_KEY = Pattern.compile(
        "^[a-z_]+/\\d{4}/\\d{2}/[0-9a-f-]{36}(\\.[a-z0-9]{1,8})?$");
    private static final Pattern EXTENSION = Pattern.compile(".*\\.([A-Za-z0-9]{1,8})$");
    private static final HexFormat HEX = HexFormat.of();

    private final Path baseDir;
    private final byte[] signingKeyBytes;
    private final Clock clock;

    public LocalFileStore(FileStoreProperties properties, Environment environment, Clock clock) {
        this.baseDir = properties.getDir().toAbsolutePath().normalize();
        this.clock = clock;
        this.signingKeyBytes = resolveSigningKey(properties.getSigningKey(), environment)
            .getBytes(StandardCharsets.UTF_8);
    }

    private static String resolveSigningKey(String configured, Environment environment) {
        if (configured != null && configured.length() >= MIN_SIGNING_KEY_CHARS) {
            return configured;
        }
        if (environment.acceptsProfiles(Profiles.of("dev", "test"))) {
            log.warn("FILE_STORE_SIGNING_KEY is missing or shorter than {} chars; using dev/test fallback key",
                MIN_SIGNING_KEY_CHARS);
            return DEV_FALLBACK_KEY;
        }
        throw new IllegalStateException(
            "FILE_STORE_SIGNING_KEY must be set and at least 32 characters outside dev/test profiles");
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
    public URI viewLink(String key, Duration ttl) {
        validateKey(key);
        long exp = clock.instant().plus(ttl).getEpochSecond();
        String sig = sign(key, exp);
        String encodedKey = URLEncoder.encode(key, StandardCharsets.UTF_8);
        return URI.create("/api/files/view?key=" + encodedKey + "&exp=" + exp + "&sig=" + sig);
    }

    /** Verifies an HMAC signature produced by {@link #viewLink(String, Duration)}. */
    public boolean verifySignature(String key, long exp, String sig) {
        if (key == null || sig == null || !VALID_KEY.matcher(key).matches()) {
            return false;
        }
        if (clock.instant().getEpochSecond() > exp) {
            return false;
        }
        String expected = sign(key, exp);
        return MessageDigest.isEqual(
            expected.getBytes(StandardCharsets.UTF_8),
            sig.getBytes(StandardCharsets.UTF_8));
    }

    private String sign(String key, long exp) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(signingKeyBytes, "HmacSHA256"));
            byte[] raw = mac.doFinal((key + ":" + exp).getBytes(StandardCharsets.UTF_8));
            return HEX.formatHex(raw);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Failed to sign file link", ex);
        }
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
        if (key == null || !VALID_KEY.matcher(key).matches()) {
            throw new IllegalArgumentException("Invalid file key format");
        }
    }
}

