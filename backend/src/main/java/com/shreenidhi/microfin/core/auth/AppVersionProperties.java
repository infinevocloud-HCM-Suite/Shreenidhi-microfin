package com.shreenidhi.microfin.core.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Minimum Android app version enforcement settings bound from {@code app.android} (T-30 rule 23). */
@ConfigurationProperties(prefix = "app.android")
public class AppVersionProperties {

    /** Oldest accepted {@code X-App-Version}; 0 (local development default) disables the check. */
    private long minVersionCode;

    /** Where a refused app downloads the current APK; sent as {@code downloadUrl} in the 426 body. */
    private String downloadUrl = "";

    public long getMinVersionCode() {
        return minVersionCode;
    }

    public void setMinVersionCode(long minVersionCode) {
        this.minVersionCode = minVersionCode;
    }

    public String getDownloadUrl() {
        return downloadUrl;
    }

    public void setDownloadUrl(String downloadUrl) {
        this.downloadUrl = downloadUrl;
    }
}
