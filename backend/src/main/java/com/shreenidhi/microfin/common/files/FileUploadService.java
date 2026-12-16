package com.shreenidhi.microfin.common.files;

import com.shreenidhi.microfin.common.files.ImageCompressor.CompressedImage;
import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Iterator;
import java.util.Objects;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

/**
 * Validates magic bytes, size/pixel limits, compresses images, stores files via {@link FileStore},
 * and schedules rollback cleanup when invoked inside a transaction (T-25 rules 1–8).
 */
@Service
@RequiredArgsConstructor
@EnableConfigurationProperties(FileUploadProperties.class)
public class FileUploadService {

    private static final Logger log = LoggerFactory.getLogger(FileUploadService.class);
    private static final int SNIFF_BYTES = 16;

    private final FileUploadProperties properties;
    private final ImageCompressor imageCompressor;
    private final FileStore fileStore;

    /** Stores an uploaded file after validation and optional image re-encoding (no transaction of its own). */
    public UploadedFile store(FileCategory category, MultipartFile file) {
        Objects.requireNonNull(category, "category must not be null");
        long startedNanos = System.nanoTime();

        if (file == null || file.isEmpty() || file.getSize() == 0L) {
            throw new FileRejectedException("FILE_EMPTY", HttpStatus.BAD_REQUEST, "Uploaded file is empty");
        }

        long inputSize = file.getSize();
        DetectedType type;
        String cleanName;
        StoredFile stored;
        boolean compressed;

        try (BufferedInputStream bis = new BufferedInputStream(file.getInputStream())) {
            bis.mark(SNIFF_BYTES + 1);
            byte[] head = bis.readNBytes(SNIFF_BYTES);
            if (head.length == 0) {
                throw new FileRejectedException("FILE_EMPTY", HttpStatus.BAD_REQUEST, "Uploaded file is empty");
            }
            type = FileTypeSniffer.sniff(head)
                .orElseThrow(() -> new FileRejectedException(
                    "FILE_TYPE_NOT_ALLOWED", HttpStatus.BAD_REQUEST, "Only JPEG, PNG, and PDF files are allowed"));

            bis.reset();

            if (type == DetectedType.PDF) {
                cleanName = FileNames.clean(file.getOriginalFilename(), DetectedType.PDF);
                if (inputSize > properties.getMaxPdfBytes()) {
                    throw new FileRejectedException(
                        "FILE_TOO_LARGE", HttpStatus.valueOf(413), "PDF exceeds maximum allowed size");
                }
                stored = fileStore.put(category, cleanName, type.contentType(), bis, inputSize);
                compressed = false;
            } else {
                cleanName = FileNames.clean(file.getOriginalFilename(), DetectedType.JPEG);
                if (inputSize > properties.getMaxImageInputBytes()) {
                    throw new FileRejectedException(
                        "FILE_TOO_LARGE", HttpStatus.valueOf(413), "Image exceeds maximum input size");
                }
                byte[] imageBytes = readBounded(bis, properties.getMaxImageInputBytes());
                inputSize = imageBytes.length;
                checkPixelDimensions(imageBytes);
                CompressedImage result = imageCompressor.compress(new ByteArrayInputStream(imageBytes), imageBytes.length);
                stored = fileStore.put(
                    category,
                    cleanName,
                    DetectedType.JPEG.contentType(),
                    new ByteArrayInputStream(result.jpeg()),
                    result.jpeg().length);
                compressed = true;
            }
        } catch (FileRejectedException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new FileRejectedException(
                "FILE_TYPE_NOT_ALLOWED", HttpStatus.BAD_REQUEST, "Unable to read uploaded file");
        }

        registerRollbackCleanup(stored.key());

        long elapsedMs = (System.nanoTime() - startedNanos) / 1_000_000L;
        log.info("file.stored key={} category={} in={} out={} ms={}",
            stored.key(), category.folderName(), inputSize, stored.size(), elapsedMs);

        return new UploadedFile(
            stored,
            cleanName,
            stored.contentType(),
            stored.size(),
            inputSize,
            compressed);
    }

    private static byte[] readBounded(InputStream in, long maxBytes) throws IOException {
        if (maxBytes > Integer.MAX_VALUE - 8) {
            throw new FileRejectedException(
                "FILE_TOO_LARGE", HttpStatus.valueOf(413), "Image exceeds maximum input size");
        }
        int limit = (int) maxBytes;
        byte[] data = in.readNBytes(limit + 1);
        if (data.length > limit) {
            throw new FileRejectedException(
                "FILE_TOO_LARGE", HttpStatus.valueOf(413), "Image exceeds maximum input size");
        }
        return data;
    }

    private void checkPixelDimensions(byte[] raw) {
        try (ImageInputStream iis = ImageIO.createImageInputStream(new ByteArrayInputStream(raw))) {
            if (iis == null) {
                throw new FileRejectedException(
                    "FILE_TYPE_NOT_ALLOWED", HttpStatus.BAD_REQUEST, "Unsupported image content");
            }
            Iterator<ImageReader> readers = ImageIO.getImageReaders(iis);
            if (!readers.hasNext()) {
                throw new FileRejectedException(
                    "FILE_TYPE_NOT_ALLOWED", HttpStatus.BAD_REQUEST, "Unsupported image content");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(iis, true, true);
                long width = reader.getWidth(0);
                long height = reader.getHeight(0);
                if (width <= 0 || height <= 0) {
                    throw new FileRejectedException(
                        "FILE_TYPE_NOT_ALLOWED", HttpStatus.BAD_REQUEST, "Unsupported image content");
                }
                long pixels = width * height;
                if (pixels > properties.getMaxImagePixels()) {
                    throw new FileRejectedException(
                        "IMAGE_TOO_LARGE_DIMENSIONS",
                        HttpStatus.BAD_REQUEST,
                        "Image pixel count exceeds maximum allowed dimensions");
                }
            } finally {
                reader.dispose();
            }
        } catch (FileRejectedException ex) {
            throw ex;
        } catch (IOException | RuntimeException ex) {
            throw new FileRejectedException(
                "FILE_TYPE_NOT_ALLOWED", HttpStatus.BAD_REQUEST, "Invalid or corrupted image header");
        }
    }

    private void registerRollbackCleanup(String key) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) {
                    try {
                        fileStore.delete(key);
                    } catch (RuntimeException ex) {
                        log.warn("Failed to delete orphan stored file key={}", key, ex);
                    }
                }
            }
        });
    }
}
