package com.shreenidhi.microfin.core.settings;

import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.core.audit.AuditEvent;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.settings.api.CreateLookupValueRequest;
import com.shreenidhi.microfin.core.settings.api.LookupTypeDto;
import com.shreenidhi.microfin.core.settings.api.LookupValueDto;
import com.shreenidhi.microfin.core.settings.api.UpdateLookupValueRequest;
import com.shreenidhi.microfin.core.settings.domain.LookupType;
import com.shreenidhi.microfin.core.settings.domain.LookupTypeRepository;
import com.shreenidhi.microfin.core.settings.domain.LookupValue;
import com.shreenidhi.microfin.core.settings.domain.LookupValueRepository;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Service managing admin-editable and system-fixed lookup lists. */
@Service
public class LookupService {

    private static final Pattern UPPER_SNAKE = Pattern.compile("^[A-Z][A-Z0-9_]*$");

    private final LookupTypeRepository lookupTypeRepository;
    private final LookupValueRepository lookupValueRepository;
    private final AuditLogService auditLogService;

    public LookupService(
        LookupTypeRepository lookupTypeRepository,
        LookupValueRepository lookupValueRepository,
        AuditLogService auditLogService
    ) {
        this.lookupTypeRepository = lookupTypeRepository;
        this.lookupValueRepository = lookupValueRepository;
        this.auditLogService = auditLogService;
    }

    @Transactional(readOnly = true)
    public List<LookupTypeDto> listAllTypesWithValues() {
        Map<Long, List<LookupValueDto>> byTypeId = lookupValueRepository.findAllByOrderBySortOrderAscCodeAsc().stream()
            .collect(Collectors.groupingBy(
                v -> v.getLookupType().getId(),
                Collectors.mapping(LookupService::toValueDto, Collectors.toList())));
        return lookupTypeRepository.findAllByOrderByNameAsc().stream()
            .map(t -> new LookupTypeDto(
                t.getId(),
                t.getCode(),
                t.getName(),
                t.isEditable(),
                byTypeId.getOrDefault(t.getId(), List.of())))
            .toList();
    }

    @Transactional(readOnly = true)
    public List<LookupValueDto> values(String typeCode, boolean includeInactive) {
        if (lookupTypeRepository.findByCode(typeCode).isEmpty()) {
            throw new NotFoundException("LookupType", typeCode);
        }
        List<LookupValue> values = includeInactive
            ? lookupValueRepository.findByLookupType_CodeOrderBySortOrderAscCodeAsc(typeCode)
            : lookupValueRepository.findByLookupType_CodeAndActiveTrueOrderBySortOrderAscCodeAsc(typeCode);
        return values.stream().map(LookupService::toValueDto).toList();
    }

    @Transactional(readOnly = true)
    public boolean exists(String typeCode, String code) {
        return code != null && lookupValueRepository.existsByLookupType_CodeAndCodeAndActiveTrue(typeCode, code);
    }

    @Transactional
    public LookupValueDto add(String typeCode, CreateLookupValueRequest request) {
        LookupType type = lookupTypeRepository.findByCode(typeCode)
            .orElseThrow(() -> new NotFoundException("LookupType", typeCode));
        if (!type.isEditable()) {
            throw new RuleViolationException(
                "LOOKUP_NOT_EDITABLE", "Lookup type " + typeCode + " values are fixed in code");
        }
        String code = request.code().trim();
        if (!UPPER_SNAKE.matcher(code).matches()) {
            throw new RuleViolationException(
                "INVALID_CODE", "Lookup code must be UPPER_SNAKE_CASE: " + code);
        }
        if (lookupValueRepository.existsByLookupType_CodeAndCode(typeCode, code)) {
            throw new ConflictException("Lookup value already exists: " + typeCode + "." + code);
        }

        LookupValue value = new LookupValue();
        value.setLookupType(type);
        value.setCode(code);
        value.setLabel(request.label().trim());
        value.setSortOrder(request.sortOrder() == null ? 0 : request.sortOrder());
        value.setActive(true);
        LookupValue saved = lookupValueRepository.saveAndFlush(value);

        LookupValueDto dto = toValueDto(saved);
        auditLogService.record(new AuditEvent(
            "sn_core", "lookup_value", saved.getId(), AuditAction.SETTING, null,
            new LookupSnapshot(type.getCode(), saved.getCode(), saved.getLabel(), saved.getSortOrder(), saved.isActive()),
            null));
        return dto;
    }

    @Transactional
    public LookupValueDto update(String typeCode, Long id, UpdateLookupValueRequest request) {
        LookupType type = lookupTypeRepository.findByCode(typeCode)
            .orElseThrow(() -> new NotFoundException("LookupType", typeCode));
        LookupValue value = lookupValueRepository.findByIdAndLookupType_Code(id, typeCode)
            .orElseThrow(() -> new NotFoundException("LookupValue", id));

        if (!Objects.equals(request.version(), value.getVersion())) {
            throw new ConflictException("Lookup value has changed; reload and try again");
        }
        boolean active = Boolean.TRUE.equals(request.active());
        if (!type.isEditable() && !active) {
            throw new RuleViolationException(
                "LOOKUP_NOT_EDITABLE", "Lookup type " + typeCode + " values cannot be deactivated");
        }

        LookupSnapshot before = new LookupSnapshot(
            type.getCode(), value.getCode(), value.getLabel(), value.getSortOrder(), value.isActive());

        value.setLabel(request.label().trim());
        value.setSortOrder(request.sortOrder() == null ? 0 : request.sortOrder());
        value.setActive(active);
        LookupValue saved = lookupValueRepository.saveAndFlush(value);

        LookupSnapshot after = new LookupSnapshot(
            type.getCode(), saved.getCode(), saved.getLabel(), saved.getSortOrder(), saved.isActive());
        auditLogService.record(new AuditEvent(
            "sn_core", "lookup_value", saved.getId(), AuditAction.SETTING, before, after, null));
        return toValueDto(saved);
    }

    private static LookupValueDto toValueDto(LookupValue v) {
        return new LookupValueDto(v.getId(), v.getCode(), v.getLabel(), v.getSortOrder(), v.isActive(), v.getVersion());
    }

    private record LookupSnapshot(String typeCode, String code, String label, int sortOrder, boolean active) {
    }
}
