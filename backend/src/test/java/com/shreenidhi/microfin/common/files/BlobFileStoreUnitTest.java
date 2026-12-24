package com.shreenidhi.microfin.common.files;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.azure.core.credential.AccessToken;
import com.azure.core.credential.TokenCredential;
import com.azure.core.http.HttpHeaders;
import com.azure.core.http.rest.SimpleResponse;
import com.azure.storage.blob.BlobClient;
import com.azure.storage.blob.BlobContainerClient;
import com.azure.storage.blob.models.BlobErrorCode;
import com.azure.storage.blob.models.BlobStorageException;
import com.azure.storage.blob.options.BlobParallelUploadOptions;
import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.time.AppTime;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import reactor.core.publisher.Mono;

/** Unit and context-wiring tests for {@link BlobFileStore} and {@link LocalFileStore} (T-29 I3, I4). */
class BlobFileStoreUnitTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-12-24T05:00:00Z"), AppTime.IST);
    private static final String SIGNING_KEY = UUID.randomUUID() + "-" + UUID.randomUUID();

    @TempDir
    java.nio.file.Path tempDir;

    @Test
    void i3DefaultAndLocalSelectLocalFileStoreWhileBlobSelectsBlobFileStoreOnly() {
        baseRunner()
            .withPropertyValues("app.files.dir=" + tempDir)
            .run(ctx -> {
                assertThat(ctx).hasSingleBean(FileStore.class);
                assertThat(ctx.getBean(FileStore.class)).isInstanceOf(LocalFileStore.class);
                assertThat(ctx).doesNotHaveBean(BlobFileStore.class);
            });

        baseRunner()
            .withPropertyValues("app.files.store=local", "app.files.dir=" + tempDir)
            .run(ctx -> {
                assertThat(ctx).hasSingleBean(FileStore.class);
                assertThat(ctx.getBean(FileStore.class)).isInstanceOf(LocalFileStore.class);
                assertThat(ctx).doesNotHaveBean(BlobFileStore.class);
            });

        blobRunnerWithReachableContainer()
            .withPropertyValues(
                "app.files.store=blob",
                "app.files.blob.endpoint=https://example.blob.core.windows.net",
                "app.files.blob.container=loan-docs")
            .run(ctx -> {
                assertThat(ctx).hasSingleBean(FileStore.class);
                assertThat(ctx.getBean(FileStore.class)).isInstanceOf(BlobFileStore.class);
                assertThat(ctx).doesNotHaveBean(LocalFileStore.class);
            });
    }

    @Test
    void i4UnreachableBlobEndpointFailsStartupWithClearMessage() throws IOException {
        int deadPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            deadPort = socket.getLocalPort();
        }

        baseRunner()
            .withBean(TokenCredential.class, () -> req -> Mono.just(
                new AccessToken("test-token", OffsetDateTime.now(FIXED_CLOCK).plusHours(1))))
            .withPropertyValues(
                "app.files.store=blob",
                "app.files.blob.endpoint=https://127.0.0.1:" + deadPort,
                "app.files.blob.container=loan-docs")
            .run(ctx -> {
                assertThat(ctx).hasFailed();
                assertThat(hasCause(ctx.getStartupFailure(), IllegalStateException.class)).isTrue();
                assertThat(ctx.getStartupFailure())
                    .hasStackTraceContaining("loan-docs")
                    .hasStackTraceContaining("not reachable");
            });
    }

    @Test
    void i4BlankOrInvalidBlobConfigurationFailsStartup() {
        baseRunner()
            .withPropertyValues("app.files.store=blob", "app.files.blob.container=loan-docs")
            .run(ctx -> assertThat(ctx).hasFailed()
                .getFailure()
                .hasRootCauseInstanceOf(IllegalStateException.class)
                .hasStackTraceContaining("FILE_STORE_BLOB_ENDPOINT"));

        baseRunner()
            .withPropertyValues(
                "app.files.store=blob",
                "app.files.blob.endpoint=https://example.blob.core.windows.net",
                "app.files.blob.container=   ")
            .run(ctx -> assertThat(ctx).hasFailed()
                .getFailure()
                .hasRootCauseInstanceOf(IllegalStateException.class)
                .hasStackTraceContaining("FILE_STORE_BLOB_CONTAINER"));

        baseRunner()
            .withPropertyValues(
                "app.files.store=blob",
                "app.files.blob.endpoint=http://example.blob.core.windows.net",
                "app.files.blob.container=loan-docs")
            .run(ctx -> assertThat(ctx).hasFailed()
                .getFailure()
                .hasRootCauseInstanceOf(IllegalStateException.class)
                .hasStackTraceContaining("must be a valid https URL"));

        baseRunner()
            .withPropertyValues("app.files.store=blobs", "app.files.dir=" + tempDir)
            .run(ctx -> assertThat(ctx).hasFailed()
                .getFailure()
                .hasStackTraceContaining("must be 'local' or 'blob'"));

        BlobContainerClient missingContainer = mock(BlobContainerClient.class);
        when(missingContainer.getBlobContainerName()).thenReturn("loan-docs");
        when(missingContainer.getAccountUrl()).thenReturn("https://example.blob.core.windows.net");
        when(missingContainer.existsWithResponse(any(), any()))
            .thenReturn(new SimpleResponse<>(null, 404, new HttpHeaders(), Boolean.FALSE));

        baseRunner()
            .withBean(BlobContainerClient.class, () -> missingContainer)
            .withPropertyValues("app.files.store=blob")
            .run(ctx -> assertThat(ctx).hasFailed()
                .getFailure()
                .hasRootCauseInstanceOf(IllegalStateException.class)
                .hasStackTraceContaining("loan-docs")
                .hasStackTraceContaining("does not exist or is not reachable"));
    }

    @Test
    void mapsBlobConflictAndNotFoundExceptionsAndStorageErrors() {
        BlobContainerClient containerClient = mock(BlobContainerClient.class);
        BlobClient blobClient = mock(BlobClient.class);
        when(containerClient.getBlobContainerName()).thenReturn("loan-docs");
        when(containerClient.getAccountUrl()).thenReturn("https://example.blob.core.windows.net");
        when(containerClient.existsWithResponse(any(), any()))
            .thenReturn(new SimpleResponse<>(null, 200, new HttpHeaders(), Boolean.TRUE));
        when(containerClient.getBlobClient(any())).thenReturn(blobClient);

        BlobStorageException alreadyExists = mock(BlobStorageException.class);
        when(alreadyExists.getStatusCode()).thenReturn(409);
        when(alreadyExists.getErrorCode()).thenReturn(BlobErrorCode.BLOB_ALREADY_EXISTS);
        when(blobClient.uploadWithResponse(any(BlobParallelUploadOptions.class), any(), any()))
            .thenThrow(alreadyExists);

        BlobStorageException missing = mock(BlobStorageException.class);
        when(missing.getStatusCode()).thenReturn(404);
        when(missing.getErrorCode()).thenReturn(BlobErrorCode.BLOB_NOT_FOUND);
        when(blobClient.getProperties()).thenThrow(missing);

        blobRunnerWithContainer(containerClient)
            .withPropertyValues("app.files.store=blob")
            .run(ctx -> {
                BlobFileStore store = ctx.getBean(BlobFileStore.class);
                byte[] bytes = "sample".getBytes(StandardCharsets.UTF_8);

                assertThatThrownBy(() -> store.put(
                    FileCategory.CUSTOMER_DOCUMENT, "doc.pdf", "application/pdf",
                    new ByteArrayInputStream(bytes), bytes.length))
                    .isInstanceOf(ConflictException.class);

                String key = "customer_document/2026/12/123e4567-e89b-12d3-a456-426614174000.pdf";
                assertThatThrownBy(() -> store.get(key)).isInstanceOf(NotFoundException.class);
                assertThat(store.size(key)).isEmpty();
                assertThatThrownBy(() -> store.viewLink("../bad", Duration.ofMinutes(5), 1L))
                    .isInstanceOf(IllegalArgumentException.class);

                BlobStorageException outage = mock(BlobStorageException.class);
                when(outage.getStatusCode()).thenReturn(503);
                when(outage.getErrorCode()).thenReturn(BlobErrorCode.SERVER_BUSY);
                when(blobClient.uploadWithResponse(any(BlobParallelUploadOptions.class), any(), any()))
                    .thenThrow(outage);

                assertThatThrownBy(() -> store.put(
                    FileCategory.CUSTOMER_DOCUMENT, "doc.pdf", "application/pdf",
                    new ByteArrayInputStream(bytes), bytes.length))
                    .isInstanceOf(UncheckedIOException.class);
            });
    }

    private static boolean hasCause(Throwable failure, Class<? extends Throwable> type) {
        for (Throwable t = failure; t != null; t = t.getCause()) {
            if (type.isInstance(t)) {
                return true;
            }
        }
        return false;
    }

    private ApplicationContextRunner baseRunner() {
        return new ApplicationContextRunner()
            .withUserConfiguration(FileStoreTestConfig.class, LocalFileStore.class, BlobFileStore.class)
            .withPropertyValues("app.files.signing-key=" + SIGNING_KEY);
    }

    private ApplicationContextRunner blobRunnerWithReachableContainer() {
        BlobContainerClient reachable = mock(BlobContainerClient.class);
        when(reachable.getBlobContainerName()).thenReturn("loan-docs");
        when(reachable.getAccountUrl()).thenReturn("https://example.blob.core.windows.net");
        when(reachable.existsWithResponse(any(), any()))
            .thenReturn(new SimpleResponse<>(null, 200, new HttpHeaders(), Boolean.TRUE));
        return blobRunnerWithContainer(reachable);
    }

    private ApplicationContextRunner blobRunnerWithContainer(BlobContainerClient client) {
        return baseRunner().withBean(BlobContainerClient.class, () -> client);
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(FileStoreProperties.class)
    static class FileStoreTestConfig {

        @Bean
        Clock clock() {
            return FIXED_CLOCK;
        }

        @Bean
        LinkSignature linkSignature(FileStoreProperties properties, org.springframework.core.env.Environment env) {
            return new LinkSignature(properties, env);
        }
    }
}
