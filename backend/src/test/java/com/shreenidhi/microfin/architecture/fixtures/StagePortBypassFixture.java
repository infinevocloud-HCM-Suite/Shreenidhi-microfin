package com.shreenidhi.microfin.architecture.fixtures;

import com.shreenidhi.microfin.core.pipeline.ApplicationStatus;
import com.shreenidhi.microfin.core.pipeline.StageChange;
import com.shreenidhi.microfin.core.pipeline.StageStatus;
import com.shreenidhi.microfin.core.pipeline.StageSubjectPort;

/** Negative ArchUnit fixture calling {@link StageSubjectPort#apply} outside {@code StageEngine}. */
public class StagePortBypassFixture {

    public void bypass(StageSubjectPort port, Long id) {
        port.apply(id, new StageChange("DISBURSEMENT", StageStatus.DONE, ApplicationStatus.DISBURSED, null));
    }
}
