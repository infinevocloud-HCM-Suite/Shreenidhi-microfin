package com.shreenidhi.microfin.common.files;

import java.nio.file.Path;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Configuration properties for {@link FileStore}. */
@ConfigurationProperties("app.files")
public class FileStoreProperties {

    private Path dir = Path.of("./data/files");
    private String signingKey = "";

    public Path getDir() {
        return dir;
    }

    public void setDir(Path dir) {
        this.dir = dir;
    }

    public String getSigningKey() {
        return signingKey;
    }

    public void setSigningKey(String signingKey) {
        this.signingKey = signingKey;
    }
}

