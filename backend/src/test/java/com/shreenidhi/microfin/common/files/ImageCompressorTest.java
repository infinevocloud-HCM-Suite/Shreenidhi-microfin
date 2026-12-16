package com.shreenidhi.microfin.common.files;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shreenidhi.microfin.common.files.ImageCompressor.CompressedImage;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Random;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/** Unit tests for {@link ImageCompressor} (T-25 U2, U3). */
class ImageCompressorTest {

    @Test
    void shrinksOversizedNoisyImageAppliesExifFlattensAlphaLeavesSmallAloneAndStripsMetadata()
        throws Exception {
        ImageCompressor compressor = new ImageCompressor(new FileUploadProperties());

        // 1) 4000x3000 noisy image -> <= 1 MB and longest side <= 2000
        byte[] hugeNoisyJpeg = encodeJpeg(randomNoiseImage(4000, 3000));
        CompressedImage shrunk = compressor.compress(new ByteArrayInputStream(hugeNoisyJpeg), hugeNoisyJpeg.length);
        assertThat(shrunk.jpeg().length).isLessThanOrEqualTo(1024 * 1024);
        assertThat(Math.max(shrunk.width(), shrunk.height())).isLessThanOrEqualTo(2000);
        assertThat(containsApp1Marker(shrunk.jpeg())).isFalse();

        // 2) Orientation-6 (90 deg CW) 400x200 landscape raw -> upright portrait (height > width) and no EXIF
        byte[] oriented6Jpeg = withExifOrientation6(encodeJpeg(solidImage(400, 200, BufferedImage.TYPE_INT_RGB)));
        CompressedImage upright = compressor.compress(
            new ByteArrayInputStream(oriented6Jpeg), oriented6Jpeg.length);
        assertThat(upright.height()).isGreaterThan(upright.width());
        assertThat(upright.width()).isEqualTo(200);
        assertThat(upright.height()).isEqualTo(400);
        assertThat(containsApp1Marker(upright.jpeg())).isFalse();

        // 3) Transparent PNG -> JPEG with white corner
        BufferedImage alphaPng = new BufferedImage(100, 100, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = alphaPng.createGraphics();
        try {
            g.setColor(Color.BLUE);
            g.fillRect(25, 25, 50, 50);
        } finally {
            g.dispose();
        }
        ByteArrayOutputStream pngOut = new ByteArrayOutputStream();
        ImageIO.write(alphaPng, "png", pngOut);
        CompressedImage flattened = compressor.compress(
            new ByteArrayInputStream(pngOut.toByteArray()), pngOut.size());
        BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(flattened.jpeg()));
        Color corner = new Color(decoded.getRGB(2, 2));
        assertThat(corner.getRed()).isGreaterThanOrEqualTo(250);
        assertThat(corner.getGreen()).isGreaterThanOrEqualTo(250);
        assertThat(corner.getBlue()).isGreaterThanOrEqualTo(250);

        // 4) Small 400x300 -> never scaled up
        byte[] small = encodeJpeg(solidImage(400, 300, BufferedImage.TYPE_INT_RGB));
        CompressedImage smallOut = compressor.compress(new ByteArrayInputStream(small), small.length);
        assertThat(smallOut.width()).isEqualTo(400);
        assertThat(smallOut.height()).isEqualTo(300);
    }

    @Test
    void largeRotatedPhotoIsDecodedToTargetSizeAndStillUpright() throws Exception {
        ImageCompressor compressor = new ImageCompressor(new FileUploadProperties());

        // 3000x1000 landscape with EXIF orientation 6 -> upright portrait, longest side exactly 2000.
        byte[] raw = withExifOrientation6(encodeJpeg(solidImage(3000, 1000, BufferedImage.TYPE_INT_RGB)));
        CompressedImage out = compressor.compress(new ByteArrayInputStream(raw), raw.length);

        assertThat(out.height()).isEqualTo(2000);
        assertThat(out.width()).isBetween(665, 668);
        assertThat(containsApp1Marker(out.jpeg())).isFalse();
    }

    @Test
    void rejectsWithUploadBusyWhenAllCompressionSlotsAreTaken() throws Exception {
        FileUploadProperties props = new FileUploadProperties();
        props.setMaxConcurrentImageCompressions(1);
        props.setCompressionWaitSeconds(0);
        ImageCompressor compressor = new ImageCompressor(props);
        byte[] small = encodeJpeg(solidImage(40, 30, BufferedImage.TYPE_INT_RGB));

        java.util.concurrent.CountDownLatch holding = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        java.io.InputStream blocking = new java.io.InputStream() {
            private final ByteArrayInputStream delegate = new ByteArrayInputStream(small);

            @Override
            public int read() {
                return delegate.read();
            }

            @Override
            public byte[] readAllBytes() {
                holding.countDown();
                try {
                    release.await();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
                return delegate.readAllBytes();
            }
        };

        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            java.util.concurrent.Future<CompressedImage> first =
                pool.submit(() -> compressor.compress(blocking, small.length));
            assertThat(holding.await(10, java.util.concurrent.TimeUnit.SECONDS)).isTrue();

            assertThatThrownBy(() -> compressor.compress(new ByteArrayInputStream(small), small.length))
                .isInstanceOf(FileRejectedException.class)
                .satisfies(ex -> {
                    FileRejectedException fre = (FileRejectedException) ex;
                    assertThat(fre.getCode()).isEqualTo("UPLOAD_BUSY");
                    assertThat(fre.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                });

            release.countDown();
            assertThat(first.get(10, java.util.concurrent.TimeUnit.SECONDS).width()).isEqualTo(40);
            // The slot is free again once the first upload finishes.
            assertThat(compressor.compress(new ByteArrayInputStream(small), small.length).width()).isEqualTo(40);
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void throwsImageNotCompressibleWhenEvenFallbackExceedsMaxStoredBytes() throws Exception {
        FileUploadProperties tightProps = new FileUploadProperties();
        tightProps.setMaxImageStoredBytes(20L * 1024L);
        ImageCompressor compressor = new ImageCompressor(tightProps);

        byte[] incompressible = encodeJpeg(randomNoiseImage(2000, 2000));
        assertThatThrownBy(() -> compressor.compress(new ByteArrayInputStream(incompressible), incompressible.length))
            .isInstanceOf(FileRejectedException.class)
            .satisfies(ex -> {
                FileRejectedException fre = (FileRejectedException) ex;
                assertThat(fre.getCode()).isEqualTo("IMAGE_NOT_COMPRESSIBLE");
                assertThat(fre.getStatus()).isEqualTo(HttpStatus.valueOf(422));
            });
    }

    private static BufferedImage randomNoiseImage(int width, int height) {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Random random = new Random(42L);
        int[] pixels = new int[width * height];
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = random.nextInt(0x1000000);
        }
        img.setRGB(0, 0, width, height, pixels, 0, width);
        return img;
    }

    private static BufferedImage solidImage(int width, int height, int type) {
        BufferedImage img = new BufferedImage(width, height, type);
        Graphics2D g = img.createGraphics();
        try {
            g.setColor(Color.DARK_GRAY);
            g.fillRect(0, 0, width, height);
        } finally {
            g.dispose();
        }
        return img;
    }

    private static byte[] encodeJpeg(BufferedImage image) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "jpeg", out);
        return out.toByteArray();
    }

    private static byte[] withExifOrientation6(byte[] jpeg) {
        byte[] app1 = new byte[] {
            (byte) 0xFF, (byte) 0xE1, 0x00, 0x20,
            'E', 'x', 'i', 'f', 0x00, 0x00,
            'M', 'M', 0x00, 0x2A, 0x00, 0x00, 0x00, 0x08,
            0x00, 0x01,
            0x01, 0x12, 0x00, 0x03, 0x00, 0x00, 0x00, 0x01, 0x00, 0x06, 0x00, 0x00,
            0x00, 0x00, 0x00, 0x00
        };
        byte[] out = new byte[jpeg.length + app1.length];
        out[0] = jpeg[0];
        out[1] = jpeg[1];
        System.arraycopy(app1, 0, out, 2, app1.length);
        System.arraycopy(jpeg, 2, out, 2 + app1.length, jpeg.length - 2);
        return out;
    }

    private static boolean containsApp1Marker(byte[] jpeg) {
        for (int i = 0; i < jpeg.length - 1; i++) {
            if ((jpeg[i] & 0xFF) == 0xFF && (jpeg[i + 1] & 0xFF) == 0xE1) {
                return true;
            }
        }
        return false;
    }
}
