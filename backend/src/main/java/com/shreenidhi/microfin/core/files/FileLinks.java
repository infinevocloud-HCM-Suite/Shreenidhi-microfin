package com.shreenidhi.microfin.core.files;

import com.shreenidhi.microfin.common.files.FileStore;
import com.shreenidhi.microfin.common.files.FileStoreProperties;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.core.audit.AuditEvent;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Issues short-lived signed document view links while recording a mandatory {@code FILE_VIEW} audit entry
 * (T-25 rule 9).
 */
@Service
@RequiredArgsConstructor
@EnableConfigurationProperties(FileStoreProperties.class)
public class FileLinks {

    private final FileStore fileStore;
    private final FileStoreProperties fileStoreProperties;
    private final AuditLogService auditLogService;
    private final Clock clock;

    /** Logs one {@code FILE_VIEW} audit row for {@code ref} and returns a short-lived signed URL. */
    @Transactional
    public FileViewLink issue(FileRef ref) {
        Objects.requireNonNull(ref, "ref must not be null");
        auditLogService.record(new AuditEvent(
            ref.schema(),
            ref.table(),
            ref.rowId(),
            AuditAction.FILE_VIEW,
            null,
            null,
            null
        ));
        Duration ttl = fileStoreProperties.getViewTtl();
        URI url = fileStore.viewLink(ref.storageKey(), ttl, CurrentUsers.require().userId());
        OffsetDateTime expiresAt = OffsetDateTime.now(clock).plus(ttl);
        return new FileViewLink(url.toString(), ref.fileName(), ref.contentType(), expiresAt);
    }
}
