package com.shreenidhi.microfin.core.files;

import java.time.OffsetDateTime;

/** Short-lived document view link returned by {@link FileLinks#issue(FileRef)} (T-25 §6). */
public record FileViewLink(
    String url,
    String fileName,
    String contentType,
    OffsetDateTime expiresAt
) {
}
