package com.shreenidhi.microfin.common.files;

import java.util.Objects;
import java.util.regex.Pattern;

/** Sanitizes original upload filenames for display/metadata while normalizing extensions (T-25 rule 5). */
public final class FileNames {

    private static final int MAX_BASE_LENGTH = 200;
    private static final Pattern CONTROL_AND_RESERVED = Pattern.compile("[\\p{Cntrl}<>:\"/\\\\|?*]");

    private FileNames() {
    }

    /** Strips paths, control/reserved chars, caps base name to 200 chars, and normalizes extension for {@code type}. */
    public static String clean(String original, DetectedType type) {
        Objects.requireNonNull(type, "type must not be null");
        String leaf = extractLeaf(original);
        String sanitized = CONTROL_AND_RESERVED.matcher(leaf).replaceAll("").trim();

        String base = stripExtension(sanitized).trim();
        if (base.length() > MAX_BASE_LENGTH) {
            base = base.substring(0, MAX_BASE_LENGTH).trim();
        }
        if (base.isEmpty()) {
            base = "file";
        }
        return base + "." + type.extension();
    }

    private static String extractLeaf(String original) {
        if (original == null) {
            return "";
        }
        int slash = Math.max(original.lastIndexOf('/'), original.lastIndexOf('\\'));
        return slash >= 0 ? original.substring(slash + 1) : original;
    }

    private static String stripExtension(String name) {
        if (name.isEmpty()) {
            return "";
        }
        int dot = name.lastIndexOf('.');
        if (dot >= 0) {
            return name.substring(0, dot);
        }
        return name;
    }
}
