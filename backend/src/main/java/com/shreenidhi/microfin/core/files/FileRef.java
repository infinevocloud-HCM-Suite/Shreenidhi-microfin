package com.shreenidhi.microfin.core.files;

/** Reference to a persisted feature file row used to log {@code FILE_VIEW} and issue a signed link (T-25 §6). */
public record FileRef(
    String schema,
    String table,
    Long rowId,
    String storageKey,
    String fileName,
    String contentType
) {
}
