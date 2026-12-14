package com.shreenidhi.microfin.common.files;

import java.util.Optional;

/**
 * Inspects leading file magic bytes to detect allowed upload formats without trusting filenames or headers
 * (T-25 rule 1).
 */
public final class FileTypeSniffer {

    private FileTypeSniffer() {
    }

    /** Detects JPEG, PNG, or PDF from up to the first 16 bytes; returns empty for null, short, or other inputs. */
    public static Optional<DetectedType> sniff(byte[] head) {
        if (head == null || head.length < 3) {
            return Optional.empty();
        }
        if (isJpeg(head)) {
            return Optional.of(DetectedType.JPEG);
        }
        if (isPng(head)) {
            return Optional.of(DetectedType.PNG);
        }
        if (isPdf(head)) {
            return Optional.of(DetectedType.PDF);
        }
        return Optional.empty();
    }

    private static boolean isJpeg(byte[] head) {
        return (head[0] & 0xFF) == 0xFF
            && (head[1] & 0xFF) == 0xD8
            && (head[2] & 0xFF) == 0xFF;
    }

    private static boolean isPng(byte[] head) {
        return head.length >= 8
            && (head[0] & 0xFF) == 0x89
            && head[1] == 0x50
            && head[2] == 0x4E
            && head[3] == 0x47
            && head[4] == 0x0D
            && head[5] == 0x0A
            && head[6] == 0x1A
            && head[7] == 0x0A;
    }

    private static boolean isPdf(byte[] head) {
        return head.length >= 5
            && head[0] == 0x25
            && head[1] == 0x50
            && head[2] == 0x44
            && head[3] == 0x46
            && head[4] == 0x2D;
    }
}
