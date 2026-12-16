package com.shreenidhi.microfin.common.files;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import net.coobird.thumbnailator.Thumbnails;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Re-encodes JPEG/PNG images to stripped JPEG under {@code maxImageStoredBytes} with EXIF uprighting,
 * white background for transparency, and quality/dimension ladder (T-25 rule 3).
 */
@Component
@EnableConfigurationProperties(FileUploadProperties.class)
public class ImageCompressor {

    private static final List<BigDecimal> PRIMARY_QUALITIES = List.of(
        new BigDecimal("0.85"),
        new BigDecimal("0.75"),
        new BigDecimal("0.65"),
        new BigDecimal("0.55")
    );
    private static final List<BigDecimal> FALLBACK_QUALITIES = List.of(
        new BigDecimal("0.75"),
        new BigDecimal("0.65"),
        new BigDecimal("0.55")
    );

    private final FileUploadProperties properties;
    private final Semaphore slots;

    public ImageCompressor(FileUploadProperties properties) {
        this.properties = properties;
        this.slots = new Semaphore(Math.max(1, properties.getMaxConcurrentImageCompressions()), true);
    }

    /** Normalized JPEG payload with output pixel dimensions and winning quality factor. */
    public record CompressedImage(byte[] jpeg, int width, int height, BigDecimal quality) {
    }

    /**
     * Decodes, orients, flattens transparency, downscales if oversized, and compresses to JPEG. At most
     * {@code maxConcurrentImageCompressions} run at once, so parallel uploads cannot exhaust the heap.
     */
    public CompressedImage compress(InputStream in, long size) {
        boolean acquired;
        try {
            acquired = slots.tryAcquire(properties.getCompressionWaitSeconds(), TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            acquired = false;
        }
        if (!acquired) {
            throw new FileRejectedException("UPLOAD_BUSY", HttpStatus.SERVICE_UNAVAILABLE,
                "Too many images are being processed; try again shortly");
        }
        try {
            return compressHoldingSlot(in);
        } finally {
            slots.release();
        }
    }

    private CompressedImage compressHoldingSlot(InputStream in) {
        byte[] rawBytes;
        try {
            rawBytes = in.readAllBytes();
        } catch (IOException ex) {
            throw new FileRejectedException("FILE_TYPE_NOT_ALLOWED", HttpStatus.BAD_REQUEST,
                "Unable to read uploaded image");
        }

        BufferedImage oriented;
        try {
            int maxSide = properties.getMaxImageSidePx();
            var builder = Thumbnails.of(new ByteArrayInputStream(rawBytes));
            // A big photo is decoded straight to the target size: Thumbnailator then reads it subsampled
            // instead of holding every source pixel (a 50 MP image would otherwise need about 200 MB).
            builder = longestSide(rawBytes) > maxSide
                ? builder.size(maxSide, maxSide).keepAspectRatio(true)
                : builder.scale(1.0);
            oriented = builder.useExifOrientation(true).asBufferedImage();
        } catch (Exception ex) {
            throw new FileRejectedException("FILE_TYPE_NOT_ALLOWED", HttpStatus.BAD_REQUEST,
                "Uploaded image could not be decoded");
        }
        if (oriented == null) {
            throw new FileRejectedException("FILE_TYPE_NOT_ALLOWED", HttpStatus.BAD_REQUEST,
                "Uploaded image could not be decoded");
        }

        BufferedImage primary = prepareRgb(scaleDownIfNeeded(oriented, properties.getMaxImageSidePx()));
        CompressedImage primaryAttempt = tryLadder(primary, PRIMARY_QUALITIES);
        if (primaryAttempt != null) {
            return primaryAttempt;
        }

        BufferedImage fallback = prepareRgb(scaleDownIfNeeded(primary, properties.getFallbackImageSidePx()));
        CompressedImage fallbackAttempt = tryLadder(fallback, FALLBACK_QUALITIES);
        if (fallbackAttempt != null) {
            return fallbackAttempt;
        }

        throw new FileRejectedException(
            "IMAGE_NOT_COMPRESSIBLE",
            HttpStatus.valueOf(422),
            "Image remains too large after compression; please retake the photo"
        );
    }

    /** Longest side from the image header, without decoding pixels; 0 when the header cannot be read. */
    private static int longestSide(byte[] raw) {
        try (ImageInputStream iis = ImageIO.createImageInputStream(new ByteArrayInputStream(raw))) {
            if (iis == null) {
                return 0;
            }
            Iterator<ImageReader> readers = ImageIO.getImageReaders(iis);
            if (!readers.hasNext()) {
                return 0;
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(iis, true, true);
                return Math.max(reader.getWidth(0), reader.getHeight(0));
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException ex) {
            return 0;
        }
    }

    private CompressedImage tryLadder(BufferedImage image, List<BigDecimal> qualities) {
        for (BigDecimal quality : qualities) {
            byte[] encoded = encodeStrippedJpeg(image, quality.floatValue());
            if (encoded.length <= properties.getMaxImageStoredBytes()) {
                return new CompressedImage(encoded, image.getWidth(), image.getHeight(), quality);
            }
        }
        return null;
    }

    private static BufferedImage scaleDownIfNeeded(BufferedImage src, int maxSide) {
        int longest = Math.max(src.getWidth(), src.getHeight());
        if (longest <= maxSide) {
            return src;
        }
        try {
            return Thumbnails.of(src)
                .size(maxSide, maxSide)
                .keepAspectRatio(true)
                .asBufferedImage();
        } catch (IOException ex) {
            throw new FileRejectedException("FILE_TYPE_NOT_ALLOWED", HttpStatus.BAD_REQUEST,
                "Failed to scale uploaded image");
        }
    }

    private static BufferedImage prepareRgb(BufferedImage src) {
        BufferedImage rgb = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = rgb.createGraphics();
        try {
            graphics.setColor(Color.WHITE);
            graphics.fillRect(0, 0, rgb.getWidth(), rgb.getHeight());
            graphics.drawImage(src, 0, 0, null);
        } finally {
            graphics.dispose();
        }
        return rgb;
    }

    private static byte[] encodeStrippedJpeg(BufferedImage rgb, float quality) {
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpeg");
        if (!writers.hasNext()) {
            throw new IllegalStateException("No JPEG ImageWriter available");
        }
        ImageWriter writer = writers.next();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ImageOutputStream ios = ImageIO.createImageOutputStream(baos)) {
            writer.setOutput(ios);
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(quality);
            writer.write(null, new IIOImage(rgb, null, null), param);
            ios.flush();
            return baos.toByteArray();
        } catch (IOException ex) {
            throw new FileRejectedException("FILE_TYPE_NOT_ALLOWED", HttpStatus.BAD_REQUEST,
                "Failed to encode JPEG image");
        } finally {
            writer.dispose();
        }
    }
}
