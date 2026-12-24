package com.shreenidhi.microfin.common.files;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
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

/** Shared key-generation, key-validation, hashing, and signed view-link helpers for {@link FileStore}. */
final class FileStoreSupport {

    private static final Pattern EXTENSION = Pattern.compile(".*\\.([A-Za-z0-9]{1,8})$");
    private static final HexFormat HEX = HexFormat.of();

    private FileStoreSupport() {
    }

    static String buildKey(FileCategory category, String originalName, LocalDate today) {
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

    static void validateKey(String key) {
        if (key == null || !LinkSignature.VALID_KEY.matcher(key).matches()) {
            throw new IllegalArgumentException("Invalid file key format");
        }
    }

    static URI viewLink(LinkSignature linkSignature, Clock clock, String key, Duration ttl, long userId) {
        validateKey(key);
        long exp = clock.instant().plus(ttl).getEpochSecond();
        String sig = linkSignature.sign(key, exp, userId);
        String encodedKey = URLEncoder.encode(key, StandardCharsets.UTF_8);
        return URI.create("/api/files/view?key=" + encodedKey + "&exp=" + exp + "&sig=" + sig);
    }

    static MessageDigest sha256Digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    static String hex(MessageDigest digest) {
        return HEX.formatHex(digest.digest());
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
}
