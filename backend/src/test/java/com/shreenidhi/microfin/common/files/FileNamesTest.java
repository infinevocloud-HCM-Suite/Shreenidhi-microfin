package com.shreenidhi.microfin.common.files;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Unit tests for {@link FileNames} (T-25 U4). */
class FileNamesTest {

    @Test
    void sanitizesPathsReservedCharsLengthAndNormalizesExtension() {
        assertThat(FileNames.clean("../../etc/passwd", DetectedType.PDF)).isEqualTo("passwd.pdf");
        assertThat(FileNames.clean("C:\\Users\\docs\\kyc\u0000<photo>:?.png", DetectedType.JPEG))
            .isEqualTo("kycphoto.jpg");

        String longName = "a".repeat(300) + ".PNG";
        assertThat(FileNames.clean(longName, DetectedType.JPEG))
            .isEqualTo("a".repeat(200) + ".jpg");

        assertThat(FileNames.clean("a.png", DetectedType.JPEG)).isEqualTo("a.jpg");
        assertThat(FileNames.clean("b.PDF", DetectedType.PDF)).isEqualTo("b.pdf");
        assertThat(FileNames.clean("   ", DetectedType.JPEG)).isEqualTo("file.jpg");
        assertThat(FileNames.clean("???.jpg", DetectedType.PDF)).isEqualTo("file.pdf");
        assertThat(FileNames.clean(null, DetectedType.JPEG)).isEqualTo("file.jpg");
    }
}
