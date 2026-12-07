package com.shreenidhi.microfin.common.files;

import java.io.InputStream;
import java.net.URI;
import java.time.Duration;

/** Abstraction over private document and export storage (local folder in dev, Blob in production). */
public interface FileStore {

    StoredFile put(FileCategory category, String originalName, String contentType, InputStream in, long size);

    InputStream get(String key);

    boolean exists(String key);

    void delete(String key);

    URI viewLink(String key, Duration ttl);
}

