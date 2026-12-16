package com.shreenidhi.microfin.core.files.api;

import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.files.FileCategory;
import com.shreenidhi.microfin.common.files.FileStore;
import com.shreenidhi.microfin.common.files.FileUploadService;
import com.shreenidhi.microfin.common.files.LinkSignature;
import com.shreenidhi.microfin.common.files.StoredFile;
import com.shreenidhi.microfin.common.files.UploadedFile;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.core.files.FileLinks;
import com.shreenidhi.microfin.core.files.FileRef;
import com.shreenidhi.microfin.core.files.FileViewLink;
import com.shreenidhi.microfin.core.identity.CorePermissions;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import javax.imageio.ImageIO;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * Dev-only backing endpoints for {@code /app/dev/shared-kit} so developers and manual mobile QA (M1/M2)
 * can exercise live preview links and multipart upload compression without Playwright mocks.
 */
@Profile("dev")
@RestController
@RequestMapping("/api/dev")
@RequiredArgsConstructor
public class DevSharedKitController {

    private static final String SAMPLE_IMAGE_ID = "1";
    private static final String SAMPLE_PDF_ID = "2";
    private static final String EXPIRED_SAMPLE_ID = "expired";

    private static final byte[] SAMPLE_PDF_BYTES = (
        "%PDF-1.4\n"
            + "1 0 obj<</Type/Catalog/Pages 2 0 R>>endobj\n"
            + "2 0 obj<</Type/Pages/Count 1/Kids[3 0 R]>>endobj\n"
            + "3 0 obj<</Type/Page/MediaBox[0 0 300 180]/Parent 2 0 R/Resources<</Font<</F1 4 0 R>>>>/Contents 5 0 R>>endobj\n"
            + "4 0 obj<</Type/Font/Subtype/Type1/BaseFont/Helvetica>>endobj\n"
            + "5 0 obj<</Length 58>>stream\n"
            + "BT /F1 14 Tf 36 100 Td (Shreenidhi Dev PDF Sample) Tj ET\n"
            + "endstream endobj\n"
            + "xref\n0 6\n"
            + "0000000000 65535 f \n"
            + "0000000009 00000 n \n"
            + "0000000056 00000 n \n"
            + "0000000111 00000 n \n"
            + "0000000229 00000 n \n"
            + "0000000297 00000 n \n"
            + "trailer<</Size 6/Root 1 0 R>>\nstartxref\n405\n%%EOF\n"
    ).getBytes(StandardCharsets.US_ASCII);

    private final FileUploadService fileUploadService;
    private final FileStore fileStore;
    private final FileLinks fileLinks;
    private final LinkSignature linkSignature;
    private final Clock clock;

    private final Map<String, SampleEntry> samples = new ConcurrentHashMap<>();

    @PreAuthorize("hasAuthority('" + CorePermissions.HOME_VIEW + "')")
    @GetMapping("/links/{id}")
    public ResponseEntity<FileViewLink> issueLink(@PathVariable String id) {
        if (EXPIRED_SAMPLE_ID.equals(id)) {
            SampleEntry entry = ensureSample(SAMPLE_IMAGE_ID);
            long expiredAtEpoch = clock.instant().minusSeconds(60).getEpochSecond();
            String sig = linkSignature.sign(entry.key(), expiredAtEpoch, CurrentUsers.require().userId());
            String encodedKey = URLEncoder.encode(entry.key(), StandardCharsets.UTF_8);
            String url = "/api/files/view?key=" + encodedKey + "&exp=" + expiredAtEpoch + "&sig=" + sig;
            OffsetDateTime expiresAt = OffsetDateTime.now(clock).minusSeconds(60);
            return ResponseEntity.ok(new FileViewLink(url, entry.fileName(), entry.contentType(), expiresAt));
        }
        if (!SAMPLE_IMAGE_ID.equals(id) && !SAMPLE_PDF_ID.equals(id)) {
            throw new NotFoundException("Dev sample", id);
        }
        SampleEntry entry = ensureSample(id);
        long rowId = SAMPLE_PDF_ID.equals(id) ? 2L : 1L;
        FileRef ref = new FileRef("sn_core", "dev_shared_kit", rowId, entry.key(), entry.fileName(), entry.contentType());
        return ResponseEntity.ok(fileLinks.issue(ref));
    }

    @PreAuthorize("hasAuthority('" + CorePermissions.HOME_VIEW + "')")
    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<UploadedFile> upload(@RequestParam("file") MultipartFile file) {
        UploadedFile uploaded = fileUploadService.store(FileCategory.CUSTOMER_DOCUMENT, file);
        String targetSlot = "application/pdf".equals(uploaded.contentType()) ? SAMPLE_PDF_ID : SAMPLE_IMAGE_ID;
        samples.put(targetSlot, new SampleEntry(uploaded.stored().key(), uploaded.fileName(), uploaded.contentType()));
        return ResponseEntity.ok(uploaded);
    }

    private SampleEntry ensureSample(String id) {
        SampleEntry existing = samples.get(id);
        if (existing != null && fileStore.exists(existing.key())) {
            return existing;
        }
        return samples.compute(id, (key, current) -> {
            if (current != null && fileStore.exists(current.key())) {
                return current;
            }
            if (SAMPLE_PDF_ID.equals(key)) {
                StoredFile stored = fileStore.put(
                    FileCategory.CUSTOMER_DOCUMENT,
                    "statement.pdf",
                    MediaType.APPLICATION_PDF_VALUE,
                    new ByteArrayInputStream(SAMPLE_PDF_BYTES),
                    SAMPLE_PDF_BYTES.length
                );
                return new SampleEntry(stored.key(), "statement.pdf", MediaType.APPLICATION_PDF_VALUE);
            }
            byte[] jpeg = createSampleJpeg();
            StoredFile stored = fileStore.put(
                FileCategory.CUSTOMER_DOCUMENT,
                "shop-front.jpg",
                MediaType.IMAGE_JPEG_VALUE,
                new ByteArrayInputStream(jpeg),
                jpeg.length
            );
            return new SampleEntry(stored.key(), "shop-front.jpg", MediaType.IMAGE_JPEG_VALUE);
        });
    }

    private static byte[] createSampleJpeg() {
        BufferedImage image = new BufferedImage(480, 320, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < 320; y++) {
            for (int x = 0; x < 480; x++) {
                int rgb = y < 80 ? 0x1976D2 : (((x / 32) + (y / 32)) % 2 == 0 ? 0xF5F7FA : 0xDCE3EC);
                image.setRGB(x, y, rgb);
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            if (!ImageIO.write(image, "jpg", out)) {
                throw new IllegalStateException("JPEG ImageWriter unavailable");
            }
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed to encode dev sample JPEG", ex);
        }
        return out.toByteArray();
    }

    private record SampleEntry(String key, String fileName, String contentType) {
    }
}
