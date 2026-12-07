package com.shreenidhi.microfin.common.jobs;

/** Work unit executed inside {@link JobRunner#runOnce}. Returns the number of affected rows. */
@FunctionalInterface
public interface JobBody {

    int run();
}

