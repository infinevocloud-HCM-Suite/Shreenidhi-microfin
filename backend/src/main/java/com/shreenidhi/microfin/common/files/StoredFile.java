package com.shreenidhi.microfin.common.files;

/** Metadata returned after storing a file in {@link FileStore}. */
public record StoredFile(String key, long size, String contentType, String sha256) {
}

