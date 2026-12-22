package com.shreenidhi.microfin.common.files;

/** Metadata returned after storing an uploaded and normalized file (T-25 §6). */
public record UploadedFile(
    StoredFile stored,
    String fileName,
    String contentType,
    long sizeBytes,
    long originalSizeBytes,
    boolean compressed
) {
}
