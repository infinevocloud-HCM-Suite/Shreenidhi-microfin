package com.shreenidhi.microfin.common.jobs;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Configuration properties for {@link JobRunner}. */
@ConfigurationProperties("app.jobs")
public class JobProperties {

    private Duration staleAfter = Duration.ofHours(6);

    public Duration getStaleAfter() {
        return staleAfter;
    }

    public void setStaleAfter(Duration staleAfter) {
        this.staleAfter = staleAfter;
    }
}

