package com.shreenidhi.microfin.business.customers;

import com.shreenidhi.microfin.business.customers.api.CustomerFileResponse;
import com.shreenidhi.microfin.business.customers.api.CustomerFileSummary;
import com.shreenidhi.microfin.business.customers.domain.Customer;
import com.shreenidhi.microfin.business.customers.domain.CustomerFile;
import com.shreenidhi.microfin.business.customers.domain.CustomerFileRepository;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.files.FileCategory;
import com.shreenidhi.microfin.common.files.FileUploadService;
import com.shreenidhi.microfin.common.files.UploadedFile;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.audit.AuditEvent;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.files.FileLinks;
import com.shreenidhi.microfin.core.files.FileRef;
import com.shreenidhi.microfin.core.files.FileViewLink;
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.core.settings.LookupService;
import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/** Manages KYC documents for business customers via T-25 {@link FileUploadService} and {@link FileLinks}. */
@Service
@RequiredArgsConstructor
public class CustomerFileService {

    static final int MAX_ACTIVE_FILES = 30;
    static final Set<String> ALLOWED_FILE_TYPES = Set.of(
        "PHOTO", "AADHAAR", "PAN", "ADDRESS_PROOF", "SIGNATURE", "BANK_STATEMENT", "CHEQUE", "OTHER"
    );

    private final CustomerFileRepository fileRepository;
    private final CustomerService customerService;
    private final FileUploadService fileUploadService;
    private final FileLinks fileLinks;
    private final StaffReadService staffReadService;
    private final LookupService lookupService;
    private final AuditLogService auditLogService;
    private final CustomerMapper mapper;
    private final Clock clock;

    @Transactional
    public CustomerFileResponse upload(Long customerId, String fileType, MultipartFile file) {
        Customer customer = customerService.loadInViewScope(customerId);
        customerService.assertActionScope(CustomerPermissions.EDIT, customer);
        return uploadInternal(customerId, fileType, file);
    }

    /** Uploads an applicant KYC file from a business loan application after stage-action verification (T-34 rule 16). */
    @Transactional
    public CustomerFileResponse uploadForApplication(Long customerId, String fileType, MultipartFile file) {
        return uploadInternal(customerId, fileType, file);
    }

    private CustomerFileResponse uploadInternal(Long customerId, String fileType, MultipartFile file) {
        String normalizedType = fileType == null ? "" : fileType.trim().toUpperCase(Locale.ROOT);
        if ("BUSINESS_PROOF_FILE".equals(normalizedType)) {
            normalizedType = "OTHER";
        }
        if (!ALLOWED_FILE_TYPES.contains(normalizedType)
                || !lookupService.exists("FILE_TYPE", normalizedType)) {
            throw new RuleViolationException("FILE_TYPE_NOT_ALLOWED_HERE",
                "File type is not allowed for customer KYC");
        }
        if (fileRepository.countByCustomerIdAndActiveTrue(customerId) >= MAX_ACTIVE_FILES) {
            throw new RuleViolationException("CUSTOMER_FILE_LIMIT",
                "Customer already has the maximum of " + MAX_ACTIVE_FILES + " active files");
        }

        UploadedFile uploaded = fileUploadService.store(FileCategory.CUSTOMER_DOCUMENT, file);

        CustomerFile entity = new CustomerFile();
        entity.setCustomerId(customerId);
        entity.setFileType(normalizedType);
        entity.setStorageKey(uploaded.stored().key());
        entity.setFileName(uploaded.fileName());
        entity.setContentType(uploaded.contentType());
        entity.setSizeBytes(uploaded.sizeBytes());
        entity.setOriginalSizeBytes(uploaded.originalSizeBytes());
        entity.setSha256(uploaded.stored().sha256());
        entity.setUploadedAt(AppTime.now(clock));
        entity.setActive(true);

        CustomerFile saved = fileRepository.saveAndFlush(entity);
        auditLogService.record(new AuditEvent(
            "sn_business",
            "customer_file",
            saved.getId(),
            AuditAction.INSERT,
            null,
            Map.of(
                "customerId", customerId,
                "fileType", normalizedType,
                "fileName", saved.getFileName(),
                "sizeBytes", saved.getSizeBytes()
            ),
            null
        ));
        return toResponses(List.of(saved)).getFirst();
    }

    @Transactional(readOnly = true)
    List<CustomerFileSummary> listActiveSummaries(Long customerId) {
        List<CustomerFile> files = fileRepository.findByCustomerIdAndActiveTrueOrderByUploadedAtDescIdDesc(customerId);
        return toResponses(files).stream()
            .map(f -> new CustomerFileSummary(
                f.id(), f.fileType(), f.fileTypeLabel(), f.fileName(), f.contentType(),
                f.sizeBytes(), f.uploadedAt(), f.uploadedByName()))
            .toList();
    }

    @Transactional(readOnly = true)
    public List<CustomerFileResponse> list(Long customerId, boolean includeRemoved) {
        customerService.loadInViewScope(customerId);
        boolean canSeeRemoved = includeRemoved && CurrentUsers.find()
            .map(u -> u.hasAction(CustomerPermissions.EDIT))
            .orElse(false);
        List<CustomerFile> files = canSeeRemoved
            ? fileRepository.findByCustomerIdOrderByUploadedAtDescIdDesc(customerId)
            : fileRepository.findByCustomerIdAndActiveTrueOrderByUploadedAtDescIdDesc(customerId);
        return toResponses(files);
    }

    @Transactional
    public FileViewLink link(Long customerId, Long fileId) {
        customerService.loadInViewScope(customerId);
        boolean canViewRemoved = CurrentUsers.find()
            .map(u -> u.hasAction(CustomerPermissions.EDIT))
            .orElse(false);
        return linkInternal(customerId, fileId, canViewRemoved);
    }

    /** Issues a file view link for an application's customer KYC without requiring {@code customer.view} (T-34 rule 17). */
    @Transactional
    public FileViewLink linkForApplication(Long customerId, Long fileId) {
        return linkInternal(customerId, fileId, false);
    }

    private FileViewLink linkInternal(Long customerId, Long fileId, boolean canViewRemoved) {
        CustomerFile file = fileRepository.findByIdAndCustomerId(fileId, customerId)
            .orElseThrow(() -> new NotFoundException("CustomerFile", fileId));
        if (!file.isActive() && !canViewRemoved) {
            throw new NotFoundException("CustomerFile", fileId);
        }
        return fileLinks.issue(new FileRef(
            "sn_business",
            "customer_file",
            file.getId(),
            file.getStorageKey(),
            file.getFileName(),
            file.getContentType()
        ));
    }

    @Transactional
    public CustomerFileResponse remove(Long customerId, Long fileId, String rawReason) {
        Customer customer = customerService.loadInViewScope(customerId);
        customerService.assertActionScope(CustomerPermissions.EDIT, customer);

        String reason = CustomerService.requireReason(rawReason);
        CustomerFile file = fileRepository.findByIdAndCustomerId(fileId, customerId)
            .orElseThrow(() -> new NotFoundException("CustomerFile", fileId));
        if (!file.isActive()) {
            throw new RuleViolationException("FILE_ALREADY_REMOVED", "File is already removed");
        }

        file.setActive(false);
        file.setRemovedAt(AppTime.now(clock));
        file.setRemovedBy(CurrentUsers.require().userId());
        file.setRemoveReason(reason);

        CustomerFile saved = fileRepository.saveAndFlush(file);
        auditLogService.record(new AuditEvent(
            "sn_business",
            "customer_file",
            saved.getId(),
            AuditAction.UPDATE,
            Map.of("active", true),
            Map.of("active", false),
            reason
        ));
        return toResponses(List.of(saved)).getFirst();
    }

    private List<CustomerFileResponse> toResponses(List<CustomerFile> files) {
        if (files.isEmpty()) {
            return List.of();
        }
        Set<Long> uploaderIds = files.stream()
            .map(CustomerFile::getCreatedBy)
            .filter(id -> id != null)
            .collect(Collectors.toSet());
        Map<Long, String> uploaderNames = staffReadService.displayNames(uploaderIds);
        Map<String, String> typeLabels = mapper.lookupLabels("FILE_TYPE");
        return files.stream()
            .map(f -> new CustomerFileResponse(
                f.getId(),
                f.getFileType(),
                typeLabels.getOrDefault(f.getFileType(), f.getFileType()),
                f.getFileName(),
                f.getContentType(),
                f.getSizeBytes(),
                f.getUploadedAt(),
                f.getCreatedBy() == null ? "" : uploaderNames.getOrDefault(f.getCreatedBy(), ""),
                f.isActive(),
                f.getRemovedAt(),
                f.getRemoveReason()
            ))
            .toList();
    }
}
