package com.shreenidhi.microfin.common.jobs;

/** Outcome of {@link JobRunner#runOnce}. */
public record JobResult(Status status, int rowsAffected, String reason) {

    public enum Status {
        RAN,
        SKIPPED
    }

    public static JobResult ran(int rowsAffected) {
        return new JobResult(Status.RAN, rowsAffected, null);
    }

    public static JobResult skipped(String reason) {
        return new JobResult(Status.SKIPPED, 0, reason);
    }

    public boolean isRan() {
        return status == Status.RAN;
    }

    public boolean isSkipped() {
        return status == Status.SKIPPED;
    }
}

