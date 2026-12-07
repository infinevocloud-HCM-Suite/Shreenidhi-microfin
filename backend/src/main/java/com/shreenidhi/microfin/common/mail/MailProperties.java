package com.shreenidhi.microfin.common.mail;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Configuration properties for outbound mailers. */
@ConfigurationProperties("app.mail")
public class MailProperties {

    private String provider = "log";
    private String fromAddress = "no-reply@shreenidhi.local";
    private String fromName = "Shreenidhi Finance";

    public String getProvider() {
        return provider;
    }

    public void setProvider(String provider) {
        this.provider = provider;
    }

    public String getFromAddress() {
        return fromAddress;
    }

    public void setFromAddress(String fromAddress) {
        this.fromAddress = fromAddress;
    }

    public String getFromName() {
        return fromName;
    }

    public void setFromName(String fromName) {
        this.fromName = fromName;
    }
}

