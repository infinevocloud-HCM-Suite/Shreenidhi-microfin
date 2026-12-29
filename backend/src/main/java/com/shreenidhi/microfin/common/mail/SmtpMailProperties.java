package com.shreenidhi.microfin.common.mail;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** SMTP transport settings for {@link SmtpMailer} (T-26 rule 17). */
@ConfigurationProperties("app.mail.smtp")
public class SmtpMailProperties {

    private String host = "";
    private int port = 587;
    private String username = "";
    private String password = "";

    public String getHost() {
        return host;
    }

    public void setHost(String host) {
        this.host = host;
    }

    public int getPort() {
        return port;
    }

    public void setPort(int port) {
        this.port = port;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }
}

