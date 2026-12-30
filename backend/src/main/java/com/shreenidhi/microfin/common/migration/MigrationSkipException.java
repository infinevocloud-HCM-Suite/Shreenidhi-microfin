package com.shreenidhi.microfin.common.migration;

/** Coded non-PII exception thrown when one loan must be rolled back and listed in {@code migration_diff}. */
public final class MigrationSkipException extends RuntimeException {

    private final String entityKind;
    private final String figure;
    private final String legacyValue;
    private final String diffCode;

    public MigrationSkipException(String entityKind, String figure, String legacyValue, String diffCode) {
        super(diffCode);
        this.entityKind = entityKind;
        this.figure = figure;
        this.legacyValue = legacyValue;
        this.diffCode = diffCode;
    }

    public String entityKind() {
        return entityKind;
    }

    public String figure() {
        return figure;
    }

    public String legacyValue() {
        return legacyValue;
    }

    public String diffCode() {
        return diffCode;
    }
}
