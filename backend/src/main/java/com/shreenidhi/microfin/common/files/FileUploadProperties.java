package com.shreenidhi.microfin.common.files;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Size and dimension guard limits for {@link FileUploadService} (T-25 rule 2). */
@ConfigurationProperties("app.files.upload")
public class FileUploadProperties {

    private long maxImageInputBytes = 15L * 1024 * 1024;
    private long maxImageStoredBytes = 1024L * 1024;
    private long maxPdfBytes = 10L * 1024 * 1024;
    private long maxImagePixels = 50_000_000L;
    private int maxImageSidePx = 2000;
    private int fallbackImageSidePx = 1400;
    /** Images decoded and re-encoded at the same time; bounds decode memory under parallel uploads. */
    private int maxConcurrentImageCompressions = 2;
    /** How long an upload waits for a compression slot before 503 UPLOAD_BUSY. */
    private long compressionWaitSeconds = 30;

    public int getMaxConcurrentImageCompressions() {
        return maxConcurrentImageCompressions;
    }

    public void setMaxConcurrentImageCompressions(int maxConcurrentImageCompressions) {
        this.maxConcurrentImageCompressions = maxConcurrentImageCompressions;
    }

    public long getCompressionWaitSeconds() {
        return compressionWaitSeconds;
    }

    public void setCompressionWaitSeconds(long compressionWaitSeconds) {
        this.compressionWaitSeconds = compressionWaitSeconds;
    }

    public long getMaxImageInputBytes() {
        return maxImageInputBytes;
    }

    public void setMaxImageInputBytes(long maxImageInputBytes) {
        this.maxImageInputBytes = maxImageInputBytes;
    }

    public long getMaxImageStoredBytes() {
        return maxImageStoredBytes;
    }

    public void setMaxImageStoredBytes(long maxImageStoredBytes) {
        this.maxImageStoredBytes = maxImageStoredBytes;
    }

    public long getMaxPdfBytes() {
        return maxPdfBytes;
    }

    public void setMaxPdfBytes(long maxPdfBytes) {
        this.maxPdfBytes = maxPdfBytes;
    }

    public long getMaxImagePixels() {
        return maxImagePixels;
    }

    public void setMaxImagePixels(long maxImagePixels) {
        this.maxImagePixels = maxImagePixels;
    }

    public int getMaxImageSidePx() {
        return maxImageSidePx;
    }

    public void setMaxImageSidePx(int maxImageSidePx) {
        this.maxImageSidePx = maxImageSidePx;
    }

    public int getFallbackImageSidePx() {
        return fallbackImageSidePx;
    }

    public void setFallbackImageSidePx(int fallbackImageSidePx) {
        this.fallbackImageSidePx = fallbackImageSidePx;
    }
}
