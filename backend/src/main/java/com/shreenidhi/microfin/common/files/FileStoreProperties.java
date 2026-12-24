package com.shreenidhi.microfin.common.files;

import java.nio.file.Path;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Configuration properties for {@link FileStore}. */
@ConfigurationProperties("app.files")
public class FileStoreProperties {

    private String store = "local";
    private Path dir = Path.of("./data/files");
    private Blob blob = new Blob();
    private String signingKey = "";
    private Duration viewTtl = Duration.ofMinutes(5);

    public String getStore() {
        return store;
    }

    public void setStore(String store) {
        this.store = store;
    }

    public Path getDir() {
        return dir;
    }

    public void setDir(Path dir) {
        this.dir = dir;
    }

    public Blob getBlob() {
        return blob;
    }

    public void setBlob(Blob blob) {
        this.blob = blob;
    }

    public String getSigningKey() {
        return signingKey;
    }

    public void setSigningKey(String signingKey) {
        this.signingKey = signingKey;
    }

    public Duration getViewTtl() {
        return viewTtl;
    }

    public void setViewTtl(Duration viewTtl) {
        this.viewTtl = viewTtl;
    }

    /** Azure Blob Storage settings used when {@code app.files.store=blob}. */
    public static class Blob {

        private String endpoint = "";
        private String container = "loan-docs";

        public String getEndpoint() {
            return endpoint;
        }

        public void setEndpoint(String endpoint) {
            this.endpoint = endpoint;
        }

        public String getContainer() {
            return container;
        }

        public void setContainer(String container) {
            this.container = container;
        }
    }
}

