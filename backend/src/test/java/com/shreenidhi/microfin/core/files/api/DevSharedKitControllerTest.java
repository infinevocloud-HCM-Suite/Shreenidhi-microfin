package com.shreenidhi.microfin.core.files.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.security.AccessAuthentications;
import com.shreenidhi.microfin.common.security.AccessClaims;
import com.shreenidhi.microfin.common.security.token.ImplicitGrants;
import com.shreenidhi.microfin.common.security.token.TokenStage;
import com.shreenidhi.microfin.common.files.FileCategory;
import com.shreenidhi.microfin.common.files.FileStore;
import com.shreenidhi.microfin.common.files.FileUploadService;
import com.shreenidhi.microfin.common.files.LinkSignature;
import com.shreenidhi.microfin.common.files.StoredFile;
import com.shreenidhi.microfin.common.files.UploadedFile;
import com.shreenidhi.microfin.core.files.FileLinks;
import com.shreenidhi.microfin.core.files.FileRef;
import com.shreenidhi.microfin.core.files.FileViewLink;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.annotation.Profile;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.util.UriComponentsBuilder;

@ExtendWith(MockitoExtension.class)
class DevSharedKitControllerTest {

    @Mock FileUploadService fileUploadService;
    @Mock FileStore fileStore;
    @Mock FileLinks fileLinks;

    private LinkSignature linkSignature;
    private Clock clock;
    private DevSharedKitController controller;

    private static final long DEV_USER_ID = 7L;

    @BeforeEach
    void setUp() {
        clock = Clock.fixed(Instant.parse("2026-12-16T09:00:00Z"), ZoneOffset.UTC);
        linkSignature = new LinkSignature(
            "test-dev-signing-secret-32-bytes-minimum".getBytes(StandardCharsets.UTF_8));
        controller = new DevSharedKitController(fileUploadService, fileStore, fileLinks, linkSignature, clock);
        // Links are signed for the acting user (spec rule 10), so the controller needs a logged-in user.
        SecurityContextHolder.getContext().setAuthentication(AccessAuthentications.from(
            new AccessClaims(DEV_USER_ID, LoanType.BUSINESS, Set.of(1L), ImplicitGrants.forStage(TokenStage.FULL)),
            "dev.user",
            "Dev User"));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void annotatedWithDevProfileOnly() {
        Profile profile = DevSharedKitController.class.getAnnotation(Profile.class);
        assertThat(profile).isNotNull();
        assertThat(profile.value()).containsExactly("dev");
    }

    @Test
    void issuesLinksForImagePdfAndExpiredAndServesUploadedSampleNext() {
        when(fileStore.put(any(), any(), any(), any(), any(Long.class)))
            .thenAnswer(inv -> {
                FileCategory cat = inv.getArgument(0);
                String name = inv.getArgument(1);
                String ct = inv.getArgument(2);
                long size = inv.getArgument(4);
                String uuid = name.endsWith(".pdf")
                    ? "22222222-2222-2222-2222-222222222222.pdf"
                    : "11111111-1111-1111-1111-111111111111.jpg";
                return new StoredFile(cat.folderName() + "/2026/12/" + uuid, size, ct, "abc");
            });
        when(fileStore.exists(any())).thenReturn(true);
        when(fileLinks.issue(any())).thenAnswer(inv -> {
            FileRef ref = inv.getArgument(0);
            return new FileViewLink(
                "/api/files/view?key=" + ref.storageKey() + "&exp=9999999999&sig=ok",
                ref.fileName(),
                ref.contentType(),
                OffsetDateTime.now(clock).plusMinutes(5));
        });

        FileViewLink imageLink = controller.issueLink("1").getBody();
        assertThat(imageLink).isNotNull();
        assertThat(imageLink.fileName()).isEqualTo("shop-front.jpg");
        assertThat(imageLink.contentType()).isEqualTo("image/jpeg");

        FileViewLink pdfLink = controller.issueLink("2").getBody();
        assertThat(pdfLink).isNotNull();
        assertThat(pdfLink.fileName()).isEqualTo("statement.pdf");
        assertThat(pdfLink.contentType()).isEqualTo("application/pdf");

        FileViewLink expiredLink = controller.issueLink("expired").getBody();
        assertThat(expiredLink).isNotNull();
        assertThat(expiredLink.url()).contains("exp=" + clock.instant().minusSeconds(60).getEpochSecond());
        assertThat(expiredLink.expiresAt()).isBefore(OffsetDateTime.now(clock));
        var expiredParams = UriComponentsBuilder.fromUriString(expiredLink.url()).build().getQueryParams();
        String expiredKey = java.net.URLDecoder.decode(expiredParams.getFirst("key"), StandardCharsets.UTF_8);
        long expiredExp = Long.parseLong(expiredParams.getFirst("exp"));
        assertThat(linkSignature.verify(expiredKey, expiredExp, DEV_USER_ID, expiredParams.getFirst("sig"))).isTrue();
        assertThat(linkSignature.verify(expiredKey, expiredExp, DEV_USER_ID + 1, expiredParams.getFirst("sig")))
            .isFalse();

        MockMultipartFile multipart = new MockMultipartFile("file", "camera.jpg", "image/jpeg", new byte[] {1, 2, 3});
        StoredFile storedUpload = new StoredFile(
            "customer_document/2026/12/33333333-3333-3333-3333-333333333333.jpg", 123L, "image/jpeg", "hash");
        when(fileUploadService.store(FileCategory.CUSTOMER_DOCUMENT, multipart))
            .thenReturn(new UploadedFile(storedUpload, "camera.jpg", "image/jpeg", 123L, 456L, true));

        UploadedFile uploaded = controller.upload(multipart).getBody();
        assertThat(uploaded).isNotNull();
        assertThat(uploaded.fileName()).isEqualTo("camera.jpg");

        FileViewLink updatedImageLink = controller.issueLink("1").getBody();
        assertThat(Objects.requireNonNull(updatedImageLink).fileName()).isEqualTo("camera.jpg");
        verify(fileLinks).issue(argThat(ref ->
            "customer_document/2026/12/33333333-3333-3333-3333-333333333333.jpg".equals(ref.storageKey())));

        assertThatThrownBy(() -> controller.issueLink("unknown"))
            .isInstanceOf(NotFoundException.class);
    }
}
