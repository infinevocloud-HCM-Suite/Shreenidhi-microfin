package com.shreenidhi.microfin.common.files;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link FileTypeSniffer} (T-25 U1). */
class FileTypeSnifferTest {

    @Test
    void detectsJpegPngAndPdfMagicBytesOnly() {
        assertThat(FileTypeSniffer.sniff(new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0}))
            .contains(DetectedType.JPEG);
        assertThat(FileTypeSniffer.sniff(new byte[] {
            (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00
        })).contains(DetectedType.PNG);
        assertThat(FileTypeSniffer.sniff("%PDF-1.7\n...".getBytes(StandardCharsets.US_ASCII)))
            .contains(DetectedType.PDF);
    }

    @Test
    void rejectsGifHtmlZipShortAndEmptyPayloads() {
        assertThat(FileTypeSniffer.sniff("GIF89a...".getBytes(StandardCharsets.US_ASCII))).isEmpty();
        assertThat(FileTypeSniffer.sniff("<html><body>hi</body></html>".getBytes(StandardCharsets.UTF_8))).isEmpty();
        assertThat(FileTypeSniffer.sniff(new byte[] {0x50, 0x4B, 0x03, 0x04, 0x14, 0x00})).isEmpty();
        assertThat(FileTypeSniffer.sniff(new byte[] {(byte) 0xFF, (byte) 0xD8})).isEmpty();
        assertThat(FileTypeSniffer.sniff(new byte[] {0x01, 0x02, 0x03})).isEmpty();
        assertThat(FileTypeSniffer.sniff(new byte[0])).isEmpty();
        assertThat(FileTypeSniffer.sniff(null)).isEmpty();
    }
}
