package com.shreenidhi.microfin.common.files;

import java.io.InputStream;
import java.net.URI;
import java.time.Duration;
import java.util.Optional;

/** Abstraction over private document and export storage (local folder in dev, Blob in production). */
public interface FileStore {

    StoredFile put(FileCategory category, String originalName, String contentType, InputStream in, long size);

    InputStream get(String key);

    default Optional<Long> size(String key) {
        return Optional.empty();
    }

    boolean exists(String key);

    void delete(String key);

    /** A short-lived link that opens {@code key} only for the user {@code userId} it was issued to. */
    URI viewLink(String key, Duration ttl, long userId);
}

