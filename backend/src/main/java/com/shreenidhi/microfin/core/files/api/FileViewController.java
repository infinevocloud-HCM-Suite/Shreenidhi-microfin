package com.shreenidhi.microfin.core.files.api;

import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.files.FileRejectedException;
import com.shreenidhi.microfin.common.files.FileStore;
import com.shreenidhi.microfin.common.files.LinkSignature;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.core.auth.AccountPermissions;
import java.io.InputStream;
import java.time.Clock;
import java.util.Locale;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

/** Streams stored files behind short-lived HMAC-signed links for logged-in {@code FULL} users (T-25 rules 10–12). */
@RestController
@RequestMapping("/api/files")
@RequiredArgsConstructor
public class FileViewController {

    private final LinkSignature linkSignature;
    private final FileStore fileStore;
    private final Clock clock;

    @PreAuthorize("hasAuthority('" + AccountPermissions.ACCOUNT_FILE_VIEW + "')")
    @GetMapping("/view")
    public ResponseEntity<StreamingResponseBody> view(
        @RequestParam(required = false) String key,
        @RequestParam(required = false) String exp,
        @RequestParam(required = false) String sig
    ) {
        Long expSeconds = parseEpochSecond(exp);
        long openerId = CurrentUsers.require().userId();
        if (key == null || expSeconds == null || sig == null
            || !linkSignature.verify(key, expSeconds, openerId, sig)) {
            throw new FileRejectedException("FILE_LINK_INVALID", HttpStatus.FORBIDDEN,
                "File link signature is invalid");
        }
        if (expSeconds < clock.instant().getEpochSecond()) {
            throw new FileRejectedException("FILE_LINK_EXPIRED", HttpStatus.FORBIDDEN,
                "File link has expired");
        }
        if (!LinkSignature.VALID_KEY.matcher(key).matches()) {
            throw new NotFoundException("File", key);
        }
        MediaType contentType = resolveAllowedMediaType(key)
            .orElseThrow(() -> new NotFoundException("File", key));
        if (!fileStore.exists(key)) {
            throw new NotFoundException("File", key);
        }

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(contentType);
        headers.setContentDisposition(ContentDisposition.inline().build());
        headers.set("X-Content-Type-Options", "nosniff");
        headers.setCacheControl(CacheControl.noStore());
        fileStore.size(key).ifPresent(headers::setContentLength);

        StreamingResponseBody body = outputStream -> {
            try (InputStream in = fileStore.get(key)) {
                in.transferTo(outputStream);
            }
        };
        return new ResponseEntity<>(body, headers, HttpStatus.OK);
    }

    private static Long parseEpochSecond(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static Optional<MediaType> resolveAllowedMediaType(String key) {
        String lower = key.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".jpg")) {
            return Optional.of(MediaType.IMAGE_JPEG);
        }
        if (lower.endsWith(".png")) {
            return Optional.of(MediaType.IMAGE_PNG);
        }
        if (lower.endsWith(".pdf")) {
            return Optional.of(MediaType.APPLICATION_PDF);
        }
        return Optional.empty();
    }
}
