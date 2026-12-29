package com.shreenidhi.microfin.common.migration;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Profile;

/** Configuration for the offline T-29 Part B file migration runner ({@code 06-files}). */
@Getter
@Setter
@Profile("migration")
@ConfigurationProperties(prefix = "app.migration.files")
public class MigrationFileProperties {

    /** {@code full} copies every eligible file; {@code trial} copies a sample and HEAD-checks the rest. */
    private String mode = "full";

    /** {@code all}, {@code business}, or {@code group}. */
    private String loanType = "all";

    /** Sample count per loan type in {@code trial} mode (T-29 rule 17). */
    private int sampleLimit = 50;

    /** Fixed worker pool size for parallel downloads (T-29 §8). */
    private int threads = 4;

    /** Retries after the first failed attempt for transient HTTP/IO errors: 2 retries = "3 tries" (T-29 §8). */
    private int maxRetries = 2;

    /** Base delay between retries in milliseconds. */
    private long retryDelayMs = 300L;

    /** HTTP connect timeout in seconds. */
    private int connectTimeoutSeconds = 10;

    /** Per-request HTTP timeout in seconds. */
    private int requestTimeoutSeconds = 30;

    /** Overall step time limit in minutes (T-29 §8). */
    private int maxRunMinutes = 60;

    /** Enables {@code http://} downloads strictly for localhost/127.0.0.1 in automated tests. */
    private boolean allowLoopbackHttp = false;
}
