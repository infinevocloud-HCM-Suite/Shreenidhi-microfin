package com.shreenidhi.microfin.common.persistence;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Read-only report datasource configuration ({@code app.reports.datasource}, T-26 rule 18). */
@ConfigurationProperties("app.reports.datasource")
public class ReportDatasourceProperties {

    private String host = "";
    private String user = "";
    private String password = "";

    public String getHost() {
        return host;
    }

    public void setHost(String host) {
        this.host = host;
    }

    public String getUser() {
        return user;
    }

    public void setUser(String user) {
        this.user = user;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }
}

