package com.shreenidhi.microfin.common.files;

import com.azure.core.credential.TokenCredential;
import com.azure.core.http.HttpClient;
import com.azure.core.http.jdk.httpclient.JdkHttpClientBuilder;
import com.azure.core.http.policy.FixedDelayOptions;
import com.azure.core.http.policy.RetryOptions;
import com.azure.core.http.rest.Response;
import com.azure.core.util.Context;
import com.azure.identity.DefaultAzureCredentialBuilder;
import com.azure.storage.blob.BlobClient;
import com.azure.storage.blob.BlobContainerClient;
import com.azure.storage.blob.BlobContainerClientBuilder;
import com.azure.storage.blob.models.BlobErrorCode;
import com.azure.storage.blob.models.BlobHttpHeaders;
import com.azure.storage.blob.models.BlobRequestConditions;
import com.azure.storage.blob.models.BlobStorageException;
import com.azure.storage.blob.models.ParallelTransferOptions;
import com.azure.storage.blob.options.BlobParallelUploadOptions;
import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.time.AppTime;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Private Azure Blob Storage {@link FileStore} implementation active when {@code app.files.store=blob}
 * (T-29 rules 1–7). Authenticates with {@link DefaultAzureCredentialBuilder} (Managed Identity in Azure)
 * and keeps all view links routed through the application.
 *
 * <p>A {@link BlobContainerClient} bean, when present, replaces the endpoint and managed-identity set-up. It
 * exists only for tests (the Azurite emulator). Main code must never define such a bean: a client built from a
 * connection string, account key or SAS token would break T-29 rule 3 and {@code CLAUDE.md} rule 8.
 */
@Component
@ConditionalOnProperty(name = "app.files.store", havingValue = "blob")
@EnableConfigurationProperties(FileStoreProperties.class)
public class BlobFileStore implements FileStore {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(3);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(30);
    private static final Duration STARTUP_READ_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration TRANSFER_TIMEOUT = Duration.ofSeconds(60);
    private static final long UPLOAD_BLOCK_BYTES = 4L * 1024 * 1024;
    /** Bounds upload buffering to about block size x concurrency, whatever the stream length. */
    private static final ParallelTransferOptions UPLOAD_TRANSFER_OPTIONS = new ParallelTransferOptions()
        .setBlockSizeLong(UPLOAD_BLOCK_BYTES)
        .setMaxSingleUploadSizeLong(UPLOAD_BLOCK_BYTES)
        .setMaxConcurrency(2);

    private final BlobContainerClient containerClient;
    private final LinkSignature linkSignature;
    private final Clock clock;

    @Autowired
    public BlobFileStore(
        FileStoreProperties properties,
        Clock clock,
        LinkSignature linkSignature,
        ObjectProvider<BlobContainerClient> containerClientProvider,
        ObjectProvider<TokenCredential> tokenCredentialProvider
    ) {
        this.clock = clock;
        this.linkSignature = linkSignature;

        BlobContainerClient provided = containerClientProvider.getIfAvailable();
        if (provided != null) {
            verifyContainerReachable(provided, provided.getBlobContainerName(), provided.getAccountUrl());
            this.containerClient = provided;
            return;
        }

        String endpoint = requireNonBlank(
            properties.getBlob().getEndpoint(),
            "FILE_STORE_BLOB_ENDPOINT must be set when app.files.store=blob");
        String container = requireNonBlank(
            properties.getBlob().getContainer(),
            "FILE_STORE_BLOB_CONTAINER must be set when app.files.store=blob");
        validateEndpointUri(endpoint);

        TokenCredential credential = tokenCredentialProvider.getIfAvailable(
            () -> new DefaultAzureCredentialBuilder().build());

        try {
            BlobContainerClient pingClient = buildContainerClient(
                endpoint,
                container,
                credential,
                STARTUP_READ_TIMEOUT,
                new RetryOptions(new FixedDelayOptions(0, Duration.ofMillis(10))));
            verifyContainerReachable(pingClient, container, endpoint);

            this.containerClient = buildContainerClient(
                endpoint,
                container,
                credential,
                READ_TIMEOUT,
                null);
        } catch (IllegalStateException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new IllegalStateException(
                "Azure Blob Storage container '" + container + "' at '" + safeEndpoint(endpoint)
                    + "' is not reachable at start-up",
                ex);
        }
    }

    @Override
    public StoredFile put(
        FileCategory category,
        String originalName,
        String contentType,
        InputStream in,
        long size
    ) {
        String key = FileStoreSupport.buildKey(category, originalName, AppTime.today(clock));
        BlobClient blobClient = containerClient.getBlobClient(key);
        CountingDigestInputStream digestStream = new CountingDigestInputStream(in);
        BlobParallelUploadOptions options = new BlobParallelUploadOptions(digestStream)
            .setParallelTransferOptions(UPLOAD_TRANSFER_OPTIONS)
            .setHeaders(new BlobHttpHeaders().setContentType(contentType))
            .setRequestConditions(new BlobRequestConditions().setIfNoneMatch("*"));
        try {
            blobClient.uploadWithResponse(options, TRANSFER_TIMEOUT, Context.NONE);
            return new StoredFile(key, digestStream.bytesRead(), contentType, digestStream.sha256Hex());
        } catch (BlobStorageException ex) {
            if (ex.getStatusCode() == 409 || BlobErrorCode.BLOB_ALREADY_EXISTS.equals(ex.getErrorCode())) {
                throw new ConflictException("File key already exists");
            }
            throw new UncheckedIOException("Failed to store file", new IOException(ex));
        } catch (UncheckedIOException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new UncheckedIOException("Failed to store file", new IOException(ex));
        }
    }

    @Override
    public InputStream get(String key) {
        FileStoreSupport.validateKey(key);
        BlobClient blobClient = containerClient.getBlobClient(key);
        try {
            blobClient.getProperties();
            return blobClient.openInputStream();
        } catch (BlobStorageException ex) {
            if (isNotFound(ex)) {
                throw new NotFoundException("File", key);
            }
            throw new UncheckedIOException("Failed to read file", new IOException(ex));
        } catch (RuntimeException ex) {
            throw new UncheckedIOException("Failed to read file", new IOException(ex));
        }
    }

    @Override
    public Optional<Long> size(String key) {
        FileStoreSupport.validateKey(key);
        BlobClient blobClient = containerClient.getBlobClient(key);
        try {
            return Optional.of(blobClient.getProperties().getBlobSize());
        } catch (BlobStorageException ex) {
            if (isNotFound(ex)) {
                return Optional.empty();
            }
            throw new UncheckedIOException("Failed to read file size", new IOException(ex));
        }
    }

    @Override
    public boolean exists(String key) {
        FileStoreSupport.validateKey(key);
        try {
            return Boolean.TRUE.equals(containerClient.getBlobClient(key).exists());
        } catch (BlobStorageException ex) {
            if (isNotFound(ex)) {
                return false;
            }
            throw new UncheckedIOException("Failed to check file existence", new IOException(ex));
        }
    }

    @Override
    public void delete(String key) {
        FileStoreSupport.validateKey(key);
        try {
            containerClient.getBlobClient(key).deleteIfExists();
        } catch (BlobStorageException ex) {
            if (isNotFound(ex)) {
                return;
            }
            throw new UncheckedIOException("Failed to delete file", new IOException(ex));
        }
    }

    @Override
    public URI viewLink(String key, Duration ttl, long userId) {
        return FileStoreSupport.viewLink(linkSignature, clock, key, ttl, userId);
    }

    private static BlobContainerClient buildContainerClient(
        String endpoint,
        String container,
        TokenCredential credential,
        Duration readTimeout,
        RetryOptions retryOptions
    ) {
        HttpClient httpClient = new JdkHttpClientBuilder()
            .connectionTimeout(CONNECT_TIMEOUT)
            .readTimeout(readTimeout)
            .responseTimeout(readTimeout)
            .build();
        BlobContainerClientBuilder builder = new BlobContainerClientBuilder()
            .httpClient(httpClient)
            .endpoint(endpoint)
            .containerName(container)
            .credential(credential);
        if (retryOptions != null) {
            builder.retryOptions(retryOptions);
        }
        return builder.buildClient();
    }

    private static void verifyContainerReachable(
        BlobContainerClient client,
        String container,
        String endpoint
    ) {
        boolean exists;
        try {
            Response<Boolean> response = client.existsWithResponse(STARTUP_READ_TIMEOUT, Context.NONE);
            exists = response != null && Boolean.TRUE.equals(response.getValue());
        } catch (RuntimeException ex) {
            throw new IllegalStateException(
                "Azure Blob Storage container '" + container + "' at '" + safeEndpoint(endpoint)
                    + "' is not reachable at start-up",
                ex);
        }
        if (!exists) {
            throw new IllegalStateException(
                "Azure Blob Storage container '" + container + "' at '" + safeEndpoint(endpoint)
                    + "' does not exist or is not reachable at start-up");
        }
    }

    private static String requireNonBlank(String value, String message) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(message);
        }
        return value.trim();
    }

    private static void validateEndpointUri(String endpoint) {
        try {
            URI uri = URI.create(endpoint);
            String scheme = uri.getScheme();
            if (scheme == null || !scheme.equalsIgnoreCase("https")
                || uri.getHost() == null || uri.getHost().isBlank()) {
                throw new IllegalStateException(
                    "FILE_STORE_BLOB_ENDPOINT must be a valid https URL: " + safeEndpoint(endpoint));
            }
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException("Invalid FILE_STORE_BLOB_ENDPOINT URL", ex);
        }
    }

    private static String safeEndpoint(String endpoint) {
        if (endpoint == null) {
            return "";
        }
        int queryIdx = endpoint.indexOf('?');
        return queryIdx >= 0 ? endpoint.substring(0, queryIdx) : endpoint;
    }

    private static boolean isNotFound(BlobStorageException ex) {
        return ex.getStatusCode() == 404
            || BlobErrorCode.BLOB_NOT_FOUND.equals(ex.getErrorCode())
            || BlobErrorCode.CONTAINER_NOT_FOUND.equals(ex.getErrorCode());
    }

    private static final class CountingDigestInputStream extends FilterInputStream {

        private final MessageDigest digest = FileStoreSupport.sha256Digest();
        private long count;

        private CountingDigestInputStream(InputStream in) {
            super(in);
        }

        @Override
        public int read() throws IOException {
            int b = super.read();
            if (b != -1) {
                digest.update((byte) b);
                count++;
            }
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int n = super.read(b, off, len);
            if (n > 0) {
                digest.update(b, off, n);
                count += n;
            }
            return n;
        }

        @Override
        public long skip(long n) throws IOException {
            if (n <= 0) {
                return 0;
            }
            byte[] buf = new byte[(int) Math.min(8192L, n)];
            long skipped = 0;
            while (skipped < n) {
                int r = read(buf, 0, (int) Math.min(buf.length, n - skipped));
                if (r == -1) {
                    break;
                }
                skipped += r;
            }
            return skipped;
        }

        @Override
        public boolean markSupported() {
            return false;
        }

        @Override
        public synchronized void mark(int readlimit) {
            // Mark/reset disabled so parallel block reads cannot rewind and double-hash bytes.
        }

        @Override
        public synchronized void reset() throws IOException {
            throw new IOException("mark/reset not supported");
        }

        private long bytesRead() {
            return count;
        }

        private String sha256Hex() {
            return FileStoreSupport.hex(digest);
        }
    }
}
