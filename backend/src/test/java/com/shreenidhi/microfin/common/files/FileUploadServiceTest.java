package com.shreenidhi.microfin.common.files;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shreenidhi.microfin.common.time.AppTime;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.Random;
import java.util.zip.CRC32;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpStatus;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

/** Unit tests for {@link FileUploadService} (T-25 U5, U6). */
class FileUploadServiceTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-12-14T07:00:00Z"), AppTime.IST);

    @TempDir
    Path tempDir;

    @Test
    void validatesTypesSizesPixelHeadersAndCompressesImages() throws Exception {
        LocalFileStore store = createStore();
        FileUploadProperties props = new FileUploadProperties();
        FileUploadService service = new FileUploadService(props, new ImageCompressor(props), store);

        // PDF 4 MB -> stored as is, compressed = false
        byte[] pdf4Mb = new byte[4 * 1024 * 1024];
        System.arraycopy("%PDF-1.7\n".getBytes(StandardCharsets.US_ASCII), 0, pdf4Mb, 0, 9);
        UploadedFile storedPdf = service.store(
            FileCategory.CUSTOMER_DOCUMENT,
            new MockMultipartFile("file", "Statement.PDF", "application/pdf", pdf4Mb));
        assertThat(storedPdf.compressed()).isFalse();
        assertThat(storedPdf.contentType()).isEqualTo("application/pdf");
        assertThat(storedPdf.fileName()).isEqualTo("Statement.pdf");
        assertThat(store.exists(storedPdf.stored().key())).isTrue();

        // PDF > maxPdfBytes (default 10 MB) -> 413 FILE_TOO_LARGE
        byte[] pdf11Mb = new byte[11 * 1024 * 1024];
        System.arraycopy("%PDF-1.7\n".getBytes(StandardCharsets.US_ASCII), 0, pdf11Mb, 0, 9);
        assertRejected(
            () -> service.store(FileCategory.CUSTOMER_DOCUMENT,
                new MockMultipartFile("file", "big.pdf", "application/pdf", pdf11Mb)),
            "FILE_TOO_LARGE", HttpStatus.valueOf(413));

        // Empty -> 400 FILE_EMPTY
        assertRejected(
            () -> service.store(FileCategory.CUSTOMER_DOCUMENT,
                new MockMultipartFile("file", "empty.jpg", "image/jpeg", new byte[0])),
            "FILE_EMPTY", HttpStatus.BAD_REQUEST);

        // HTML named .jpg -> 400 FILE_TYPE_NOT_ALLOWED
        assertRejected(
            () -> service.store(FileCategory.CUSTOMER_DOCUMENT,
                new MockMultipartFile("file", "photo.jpg", "image/jpeg",
                    "<html><body>evil</body></html>".getBytes(StandardCharsets.UTF_8))),
            "FILE_TYPE_NOT_ALLOWED", HttpStatus.BAD_REQUEST);

        // Huge pixel header (10000 x 6000 = 60 MP > 50 MP limit) -> 400 IMAGE_TOO_LARGE_DIMENSIONS
        byte[] hugePngHeader = minimalPngHeader(10_000, 6_000);
        assertRejected(
            () -> service.store(FileCategory.CUSTOMER_DOCUMENT,
                new MockMultipartFile("file", "bomb.png", "image/png", hugePngHeader)),
            "IMAGE_TOO_LARGE_DIMENSIONS", HttpStatus.BAD_REQUEST);

        // Large JPEG (~8 MB) -> compressed JPEG under 1 MB
        byte[] rawJpeg = paddedNoisyJpeg(3000, 2200, 8 * 1024 * 1024);
        UploadedFile compressedImg = service.store(
            FileCategory.CUSTOMER_DOCUMENT,
            new MockMultipartFile("file", "camera.jpeg", "image/jpeg", rawJpeg));
        assertThat(compressedImg.compressed()).isTrue();
        assertThat(compressedImg.contentType()).isEqualTo("image/jpeg");
        assertThat(compressedImg.fileName()).isEqualTo("camera.jpg");
        assertThat(compressedImg.sizeBytes()).isLessThanOrEqualTo(1024L * 1024L);
        assertThat(store.exists(compressedImg.stored().key())).isTrue();

        // PNG re-encoded as JPEG -> caller metadata filename renamed to .jpg
        BufferedImage png = new BufferedImage(100, 80, BufferedImage.TYPE_INT_ARGB);
        Graphics2D pngG = png.createGraphics();
        pngG.setColor(Color.BLUE);
        pngG.fillRect(0, 0, 100, 80);
        pngG.dispose();
        ByteArrayOutputStream pngOut = new ByteArrayOutputStream();
        ImageIO.write(png, "png", pngOut);
        UploadedFile convertedPng = service.store(
            FileCategory.CUSTOMER_DOCUMENT,
            new MockMultipartFile("file", "scan.png", "image/png", pngOut.toByteArray()));
        assertThat(convertedPng.compressed()).isTrue();
        assertThat(convertedPng.contentType()).isEqualTo("image/jpeg");
        assertThat(convertedPng.fileName()).isEqualTo("scan.jpg");
        assertThat(convertedPng.stored().key()).endsWith(".jpg");
    }

    @Test
    void imageOverMaxInputBytesIsRejected413ByTheServiceItself() throws Exception {
        LocalFileStore store = createStore();
        FileUploadProperties props = new FileUploadProperties();
        props.setMaxImageInputBytes(64 * 1024);
        FileUploadService service = new FileUploadService(props, new ImageCompressor(props), store);

        // Rule 2: the service's own image-input limit, independent of Spring's multipart limit.
        byte[] jpeg = paddedNoisyJpeg(200, 150, 100 * 1024);
        assertRejected(
            () -> service.store(FileCategory.CUSTOMER_DOCUMENT,
                new MockMultipartFile("file", "big.jpg", "image/jpeg", jpeg)),
            "FILE_TOO_LARGE", HttpStatus.valueOf(413));
    }

    @Test
    void truncatedJpegIsRejectedAsFileTypeNotAllowed() throws Exception {
        LocalFileStore store = createStore();
        FileUploadProperties props = new FileUploadProperties();
        FileUploadService service = new FileUploadService(props, new ImageCompressor(props), store);

        // Edge case: JPEG magic bytes pass the sniffer, but the file stops before the frame header.
        byte[] whole = paddedNoisyJpeg(120, 90, 0);
        byte[] truncated = java.util.Arrays.copyOf(whole, 20);
        assertRejected(
            () -> service.store(FileCategory.CUSTOMER_DOCUMENT,
                new MockMultipartFile("file", "cut.jpg", "image/jpeg", truncated)),
            "FILE_TYPE_NOT_ALLOWED", HttpStatus.BAD_REQUEST);
    }

    @Test
    void deletesStoredFileOnTransactionRollbackAndKeepsOnCommit() {
        LocalFileStore store = createStore();
        FileUploadProperties props = new FileUploadProperties();
        FileUploadService service = new FileUploadService(props, new ImageCompressor(props), store);
        TransactionTemplate txTemplate = new TransactionTemplate(new InMemoryTxManager());

        byte[] pdf = "%PDF-1.7\n1 0 obj\n".getBytes(StandardCharsets.US_ASCII);

        String rolledBackKey = txTemplate.execute(status -> {
            UploadedFile uploaded = service.store(
                FileCategory.CUSTOMER_DOCUMENT,
                new MockMultipartFile("file", "roll.pdf", "application/pdf", pdf));
            assertThat(store.exists(uploaded.stored().key())).isTrue();
            status.setRollbackOnly();
            return uploaded.stored().key();
        });
        assertThat(store.exists(rolledBackKey)).isFalse();

        String committedKey = txTemplate.execute(status -> {
            UploadedFile uploaded = service.store(
                FileCategory.CUSTOMER_DOCUMENT,
                new MockMultipartFile("file", "commit.pdf", "application/pdf", pdf));
            return uploaded.stored().key();
        });
        assertThat(store.exists(committedKey)).isTrue();
    }

    private LocalFileStore createStore() {
        FileStoreProperties props = new FileStoreProperties();
        props.setDir(tempDir);
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("test");
        return new LocalFileStore(props, env, FIXED_CLOCK);
    }

    private static void assertRejected(
        org.assertj.core.api.ThrowableAssert.ThrowingCallable call,
        String expectedCode,
        HttpStatus expectedStatus
    ) {
        assertThatThrownBy(call)
            .isInstanceOf(FileRejectedException.class)
            .satisfies(ex -> {
                FileRejectedException fre = (FileRejectedException) ex;
                assertThat(fre.getCode()).isEqualTo(expectedCode);
                assertThat(fre.getStatus()).isEqualTo(expectedStatus);
            });
    }

    private static byte[] paddedNoisyJpeg(int w, int h, int minBytes) throws Exception {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, w, h);
        } finally {
            g.dispose();
        }
        Random r = new Random(7L);
        int[] px = new int[w * h];
        for (int i = 0; i < px.length; i++) {
            px[i] = r.nextInt(0x1000000);
        }
        img.setRGB(0, 0, w, h, px, 0, w);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "jpeg", out);
        byte[] base = out.toByteArray();
        if (base.length >= minBytes) {
            return base;
        }
        byte[] padded = new byte[minBytes];
        System.arraycopy(base, 0, padded, 0, base.length);
        return padded;
    }

    private static byte[] minimalPngHeader(int width, int height) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A}, 0, 8);
        byte[] ihdrData = ByteBuffer.allocate(13)
            .putInt(width)
            .putInt(height)
            .put((byte) 8)
            .put((byte) 2)
            .put((byte) 0)
            .put((byte) 0)
            .put((byte) 0)
            .array();
        out.write(new byte[] {0, 0, 0, 13}, 0, 4);
        out.write(new byte[] {'I', 'H', 'D', 'R'}, 0, 4);
        out.write(ihdrData, 0, ihdrData.length);
        CRC32 crc = new CRC32();
        crc.update(new byte[] {'I', 'H', 'D', 'R'});
        crc.update(ihdrData);
        byte[] crcBytes = ByteBuffer.allocate(4).putInt((int) crc.getValue()).array();
        out.write(crcBytes, 0, 4);
        return out.toByteArray();
    }

    private static class InMemoryTxManager extends AbstractPlatformTransactionManager {

        @Override
        protected Object doGetTransaction() {
            return new Object();
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {
            // No-op in-memory transaction used to exercise Spring transaction synchronizations.
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
            // Committed.
        }

        @Override
        protected void doRollback(DefaultTransactionStatus status) {
            // Rolled back.
        }

        @Override
        protected boolean isExistingTransaction(Object transaction) {
            return false;
        }

        @Override
        protected void doSetRollbackOnly(DefaultTransactionStatus status) {
            // Rollback-only flag tracked by TransactionStatus.
        }
    }
}
