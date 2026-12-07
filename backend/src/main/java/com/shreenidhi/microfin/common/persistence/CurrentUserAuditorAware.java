package com.shreenidhi.microfin.common.persistence;

import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.common.security.JobActor;
import java.util.Optional;
import org.springframework.data.domain.AuditorAware;
import org.springframework.stereotype.Component;

/** Resolves the auditing user id from {@link CurrentUsers}, else {@link JobActor}; fails if neither is present. */
@Component("currentUserAuditorAware")
public class CurrentUserAuditorAware implements AuditorAware<Long> {

    @Override
    public Optional<Long> getCurrentAuditor() {
        Optional<Long> userId = CurrentUsers.find().map(CurrentUser::userId);
        if (userId.isPresent()) {
            return userId;
        }
        Optional<Long> jobId = JobActor.get();
        if (jobId.isPresent()) {
            return jobId;
        }
        throw new IllegalStateException("no auditor: write outside a request or a job");
    }
}

