package com.shreenidhi.microfin.common.migration;

import com.shreenidhi.microfin.common.files.DetectedType;
import com.shreenidhi.microfin.common.files.FileCategory;
import com.shreenidhi.microfin.common.files.FileNames;
import com.shreenidhi.microfin.common.files.FileStore;
import com.shreenidhi.microfin.common.files.FileTypeSniffer;
import com.shreenidhi.microfin.common.files.FileUploadProperties;
import com.shreenidhi.microfin.common.files.StoredFile;
import com.shreenidhi.microfin.common.time.AppTime;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Shared HTTPS downloader, magic-byte sniffer, size guard, retry loop, and DB-rollback helper for
 * T-29 Part B ({@code 06-files}). Never logs raw legacy URLs, filenames, or driver messages (rule 18).
 */
@Slf4j
@Component
@Profile("migration")
@EnableConfigurationProperties({MigrationFileProperties.class, FileUploadProperties.class})
public class MigrationFileSupport {

    private static final int SNIFF_BYTES = 16;

    private final MigrationFileProperties props;
    private final FileUploadProperties uploadProps;
    private final FileStore fileStore;
    private final JdbcTemplate jdbc;
    private final MigrationJdbcSupport jdbcSupport;
    private final Clock clock;
    private final HttpClient httpClient;
    private final Object diffLock = new Object();

    public MigrationFileSupport(
        MigrationFileProperties props,
        FileUploadProperties uploadProps,
        FileStore fileStore,
        JdbcTemplate jdbc,
        MigrationJdbcSupport jdbcSupport,
        Clock clock
    ) {
        this.props = props;
        this.uploadProps = uploadProps;
        this.fileStore = fileStore;
        this.jdbc = jdbc;
        this.jdbcSupport = jdbcSupport;
        this.clock = clock;
        this.httpClient = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(Math.max(1, props.getConnectTimeoutSeconds())))
            .build();
    }

    /** Creates the configured worker pool (default 4 threads). */
    public ExecutorService newWorkerPool() {
        return Executors.newFixedThreadPool(Math.max(1, props.getThreads()));
    }

    /** Returns the current instant via the injected application clock. */
    public Instant nowInstant() {
        return AppTime.instant(clock);
    }

    /** Thread-safe diff writer so parallel file workers never interleave SQL/decisions unsafely. */
    public void recordDiff(
        Long runId,
        String loanType,
        String kind,
        String legacyKey,
        String figure,
        String legacyVal,
        String newVal,
        String diff
    ) {
        synchronized (diffLock) {
            jdbcSupport.recordDiff(runId, loanType, kind, legacyKey, figure, legacyVal, newVal, diff);
        }
    }

    /** Probes lowercase column names of a legacy or target table. */
    public Set<String> columnSet(String schema, String table) {
        Set<String> cols = new HashSet<>();
        for (String name : jdbc.queryForList(
            "SELECT LOWER(column_name) FROM information_schema.columns WHERE table_schema = ? AND table_name = ?",
            String.class, schema, table)) {
            cols.add(name);
        }
        return cols;
    }

    /** Picks the first present column name from {@code candidates}. */
    public static String pickCol(Set<String> cols, String... candidates) {
        for (String c : candidates) {
            if (cols.contains(c)) {
                return c;
            }
        }
        return null;
    }

    /** Validates and downloads {@code rawUrl}, sniffs content type, enforces size limits, and stores via {@link FileStore}. */
    public DownloadResult downloadAndStore(
        String codedKey,
        FileCategory category,
        String rawUrl,
        String rawFileName
    ) {
        URI uri = parseAllowedUri(rawUrl);
        if (uri == null) {
            return DownloadResult.skipped("INVALID_URL");
        }
        int totalAttempts = 1 + Math.max(0, props.getMaxRetries());
        String lastFailure = "DOWNLOAD_FAILED";

        for (int attempt = 1; attempt <= totalAttempts; attempt++) {
            AttemptResult res = attemptDownload(codedKey, category, uri, rawFileName);
            if (res.success()) {
                return DownloadResult.ok(res.stored(), res.cleanName(), res.originalSize());
            }
            lastFailure = res.errorCode();
            if (!res.retryable() || attempt == totalAttempts) {
                break;
            }
            sleepRetry(codedKey, attempt);
        }
        return DownloadResult.skipped(lastFailure);
    }

    /** Runs a lightweight HTTP HEAD (or 0-byte Range fallback on 405) for trial mode verification. */
    public String headCheck(String codedKey, String rawUrl) {
        URI uri = parseAllowedUri(rawUrl);
        if (uri == null) {
            return "INVALID_URL";
        }
        int totalAttempts = 1 + Math.min(1, Math.max(0, props.getMaxRetries()));
        for (int attempt = 1; attempt <= totalAttempts; attempt++) {
            try {
                HttpRequest req = HttpRequest.newBuilder(uri)
                    .method("HEAD", HttpRequest.BodyPublishers.noBody())
                    .timeout(Duration.ofSeconds(Math.max(1, props.getRequestTimeoutSeconds())))
                    .build();
                HttpResponse<Void> resp = httpClient.send(req, HttpResponse.BodyHandlers.discarding());
                int code = resp.statusCode();
                if (code == 405) {
                    return rangeProbeCheck(codedKey, uri);
                }
                if (code >= 200 && code < 300) {
                    return "OK";
                }
                if (code == 404 || code == 410) {
                    return "HTTP_NOT_FOUND";
                }
                if (code >= 500 || code == 429) {
                    if (attempt < totalAttempts) {
                        sleepRetry(codedKey, attempt);
                        continue;
                    }
                    return "HTTP_" + code;
                }
                return "HTTP_" + code;
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return "INTERRUPTED";
            } catch (IOException ex) {
                if (attempt < totalAttempts) {
                    sleepRetry(codedKey, attempt);
                    continue;
                }
                log.warn("T-29 HEAD check failed for {} error={}", codedKey, ex.getClass().getSimpleName());
                return "BROKEN_LINK";
            }
        }
        return "BROKEN_LINK";
    }

    /** Executes {@code dbInsert}; deletes {@code stored} from {@link FileStore} if the insert throws (T-29 §8). */
    public void insertWithRollback(String codedKey, StoredFile stored, Runnable dbInsert) {
        try {
            dbInsert.run();
        } catch (RuntimeException ex) {
            try {
                fileStore.delete(stored.key());
            } catch (RuntimeException delEx) {
                log.warn("T-29 rollback delete failed for {} storageKey={} error={}",
                    codedKey, stored.key(), delEx.getClass().getSimpleName());
            }
            throw ex;
        }
    }

    private String rangeProbeCheck(String codedKey, URI uri) throws IOException, InterruptedException {
        HttpRequest req = HttpRequest.newBuilder(uri)
            .GET()
            .header("Range", "bytes=0-0")
            .timeout(Duration.ofSeconds(Math.max(1, props.getRequestTimeoutSeconds())))
            .build();
        HttpResponse<InputStream> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream body = resp.body()) {
            int code = resp.statusCode();
            if (code >= 200 && code < 300) {
                return "OK";
            }
            return (code == 404 || code == 410) ? "HTTP_NOT_FOUND" : "HTTP_" + code;
        }
    }

    private AttemptResult attemptDownload(String codedKey, FileCategory category, URI uri, String rawFileName) {
        Path tempFile = null;
        try {
            HttpRequest req = HttpRequest.newBuilder(uri)
                .GET()
                .timeout(Duration.ofSeconds(Math.max(1, props.getRequestTimeoutSeconds())))
                .build();
            HttpResponse<InputStream> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofInputStream());
            int status = resp.statusCode();
            if (status == 404 || status == 410) {
                drainQuietly(resp.body());
                return AttemptResult.fail("HTTP_NOT_FOUND", false);
            }
            if (status == 429 || status >= 500) {
                drainQuietly(resp.body());
                return AttemptResult.fail("HTTP_" + status, true);
            }
            if (status < 200 || status >= 300) {
                drainQuietly(resp.body());
                return AttemptResult.fail("HTTP_" + status, false);
            }

            try (InputStream in = resp.body()) {
                byte[] head = in.readNBytes(SNIFF_BYTES);
                if (head.length == 0) {
                    return AttemptResult.fail("EMPTY_FILE", false);
                }
                Optional<DetectedType> detectedOpt = FileTypeSniffer.sniff(head);
                if (detectedOpt.isEmpty()) {
                    return AttemptResult.fail("TYPE_NOT_ALLOWED", false);
                }
                DetectedType type = detectedOpt.get();
                long maxBytes = type == DetectedType.PDF
                    ? uploadProps.getMaxPdfBytes()
                    : uploadProps.getMaxImageInputBytes();
                long headerLen = resp.headers().firstValueAsLong("Content-Length").orElse(-1L);
                if (headerLen > maxBytes) {
                    return AttemptResult.fail("FILE_TOO_LARGE", false);
                }
                if (head.length > maxBytes) {
                    return AttemptResult.fail("FILE_TOO_LARGE", false);
                }

                tempFile = Files.createTempFile("sn-mig-", "." + type.extension());
                long total = copyBounded(head, in, tempFile, maxBytes);
                if (total < 0) {
                    return AttemptResult.fail("FILE_TOO_LARGE", false);
                }

                String cleanName = FileNames.clean(rawFileName, type);
                try (InputStream storedIn = Files.newInputStream(tempFile)) {
                    StoredFile stored = fileStore.put(category, cleanName, type.contentType(), storedIn, total);
                    return AttemptResult.ok(stored, cleanName, total);
                }
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return AttemptResult.fail("INTERRUPTED", false);
        } catch (IOException | RuntimeException ex) {
            log.warn("T-29 download failed for {} error={}", codedKey, ex.getClass().getSimpleName());
            return AttemptResult.fail("DOWNLOAD_FAILED", true);
        } finally {
            if (tempFile != null) {
                try {
                    Files.deleteIfExists(tempFile);
                } catch (IOException ignored) {
                    // Best-effort cleanup of temp file
                }
            }
        }
    }

    private long copyBounded(byte[] head, InputStream rest, Path target, long maxBytes) throws IOException {
        long written = 0L;
        try (OutputStream out = Files.newOutputStream(target)) {
            out.write(head);
            written += head.length;
            byte[] buf = new byte[8192];
            int n;
            while ((n = rest.read(buf)) != -1) {
                written += n;
                if (written > maxBytes) {
                    return -1L;
                }
                out.write(buf, 0, n);
            }
        }
        return written;
    }

    private URI parseAllowedUri(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            return null;
        }
        try {
            URI uri = URI.create(rawUrl.trim());
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            if (uri.getHost() == null || uri.getHost().isBlank()) {
                return null;
            }
            if ("https".equals(scheme)) {
                return uri;
            }
            if ("http".equals(scheme) && props.isAllowLoopbackHttp() && isLoopbackHost(uri.getHost())) {
                return uri;
            }
            return null;
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static boolean isLoopbackHost(String host) {
        String h = host.trim().toLowerCase(Locale.ROOT);
        return "localhost".equals(h) || "127.0.0.1".equals(h) || "::1".equals(h) || "[::1]".equals(h);
    }

    private static void drainQuietly(InputStream in) {
        if (in != null) {
            try {
                in.close();
            } catch (IOException ignored) {
                // ignore close error on non-2xx body
            }
        }
    }

    private void sleepRetry(String codedKey, int attempt) {
        long delay = Math.max(0L, props.getRetryDelayMs()) * attempt;
        if (delay == 0L) {
            return;
        }
        try {
            Thread.sleep(delay);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            log.warn("T-29 retry wait interrupted for {}", codedKey);
        }
    }

    /** Executes {@code items} with 4 workers, handling trial sampling vs HEAD checks, deadlines, and rollback. */
    public <T> BatchExecutionResult executeFileBatch(
        Long runId,
        String loanType,
        String mode,
        int sampleLimit,
        Instant deadline,
        List<T> items,
        Function<T, FileWorkSpec> specFn,
        FileRowInserter<T> rowInserter
    ) {
        if (items.isEmpty()) {
            return new BatchExecutionResult(0, 0, 0, 0, 0L);
        }
        int downloadCount = "TRIAL".equals(mode) ? Math.min(items.size(), Math.max(0, sampleLimit)) : items.size();
        List<T> toDownload = items.subList(0, downloadCount);
        List<T> toHeadCheck = "TRIAL".equals(mode) ? items.subList(downloadCount, items.size()) : List.of();

        AtomicInteger copied = new AtomicInteger();
        AtomicInteger skippedFailed = new AtomicInteger();
        AtomicInteger headChecked = new AtomicInteger();
        AtomicInteger headBroken = new AtomicInteger();
        AtomicLong bytesCopied = new AtomicLong();

        ExecutorService pool = newWorkerPool();
        try {
            List<Future<?>> futures = new ArrayList<>(items.size());
            for (T item : toDownload) {
                futures.add(pool.submit(() -> runSingleDownload(
                    runId, loanType, deadline, item, specFn.apply(item), rowInserter,
                    copied, skippedFailed, bytesCopied)));
            }
            for (T item : toHeadCheck) {
                futures.add(pool.submit(() -> runSingleHeadCheck(
                    runId, loanType, deadline, specFn.apply(item), headChecked, headBroken)));
            }
            awaitAll(futures);
        } finally {
            pool.shutdownNow();
        }
        return new BatchExecutionResult(
            copied.get(), skippedFailed.get(), headChecked.get(), headBroken.get(), bytesCopied.get());
    }

    private <T> void runSingleDownload(
        Long runId,
        String loanType,
        Instant deadline,
        T item,
        FileWorkSpec spec,
        FileRowInserter<T> rowInserter,
        AtomicInteger copied,
        AtomicInteger skippedFailed,
        AtomicLong bytesCopied
    ) {
        if (nowInstant().isAfter(deadline)) {
            skippedFailed.incrementAndGet();
            recordDiff(runId, loanType, "FILE_SKIPPED", spec.codedKey(), "download", "PENDING", "SKIPPED", "TIMED_OUT");
            return;
        }
        DownloadResult res = downloadAndStore(spec.codedKey(), spec.category(), spec.rawUrl(), spec.rawFileName());
        if (!res.success()) {
            skippedFailed.incrementAndGet();
            recordDiff(runId, loanType, "FILE_SKIPPED", spec.codedKey(), "download", "PRESENT", "SKIPPED", res.errorCode());
            return;
        }
        try {
            insertWithRollback(spec.codedKey(), res.stored(), () -> rowInserter.insert(item, res));
            copied.incrementAndGet();
            bytesCopied.addAndGet(res.stored().size());
        } catch (RuntimeException ex) {
            skippedFailed.incrementAndGet();
            recordDiff(runId, loanType, "FILE_SKIPPED", spec.codedKey(),
                "db_insert", "PRESENT", "ROLLED_BACK", "DB_INSERT_" + ex.getClass().getSimpleName());
        }
    }

    private void runSingleHeadCheck(
        Long runId,
        String loanType,
        Instant deadline,
        FileWorkSpec spec,
        AtomicInteger headChecked,
        AtomicInteger headBroken
    ) {
        if (nowInstant().isAfter(deadline)) {
            headBroken.incrementAndGet();
            recordDiff(runId, loanType, "FILE_HEAD_CHECK", spec.codedKey(), "head_check", "PRESENT", "SKIPPED", "TIMED_OUT");
            return;
        }
        headChecked.incrementAndGet();
        String status = headCheck(spec.codedKey(), spec.rawUrl());
        if (!"OK".equals(status)) {
            headBroken.incrementAndGet();
            recordDiff(runId, loanType, "FILE_BROKEN_LINK", spec.codedKey(), "head_check", "PRESENT", "UNREACHABLE", status);
        }
    }

    private static void awaitAll(List<Future<?>> futures) {
        for (Future<?> f : futures) {
            try {
                f.get();
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("INTERRUPTED", ex);
            } catch (ExecutionException ex) {
                Throwable cause = ex.getCause();
                if (cause instanceof RuntimeException re) {
                    throw re;
                }
                throw new IllegalStateException("FILE_WORKER_FAILED", cause);
            }
        }
    }

    /** Metadata describing one file to download or HEAD-check. */
    public record FileWorkSpec(String codedKey, FileCategory category, String rawUrl, String rawFileName) {
    }

    /** Inserts the target DB row for a downloaded file. */
    @FunctionalInterface
    public interface FileRowInserter<T> {
        void insert(T item, DownloadResult download);
    }

    /** Counts from executing a parallel batch of downloads / HEAD checks. */
    public record BatchExecutionResult(
        int copied,
        int skippedFailed,
        int headChecked,
        int headBroken,
        long bytesCopied
    ) {
    }

    /** Outcome of a download attempt returned to loan-type copiers. */
    public record DownloadResult(boolean success, StoredFile stored, String sanitizedFileName, long originalSizeBytes, String errorCode) {
        static DownloadResult ok(StoredFile stored, String cleanName, long size) {
            return new DownloadResult(true, stored, cleanName, size, null);
        }

        static DownloadResult skipped(String errorCode) {
            return new DownloadResult(false, null, null, 0L, errorCode);
        }
    }

    private record AttemptResult(boolean success, StoredFile stored, String cleanName, long originalSize, String errorCode, boolean retryable) {
        static AttemptResult ok(StoredFile stored, String cleanName, long size) {
            return new AttemptResult(true, stored, cleanName, size, null, false);
        }

        static AttemptResult fail(String code, boolean retryable) {
            return new AttemptResult(false, null, null, 0L, code, retryable);
        }
    }
}
