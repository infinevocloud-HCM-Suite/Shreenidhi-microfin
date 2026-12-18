package com.shreenidhi.microfin.core.settings;

import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.core.audit.AuditEvent;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.settings.api.AppSettingDto;
import com.shreenidhi.microfin.core.settings.api.UpdateAppSettingRequest;
import com.shreenidhi.microfin.core.settings.domain.AppSetting;
import com.shreenidhi.microfin.core.settings.domain.AppSettingRepository;
import com.shreenidhi.microfin.core.settings.domain.ValueType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** DB-backed implementation of {@link AppSettings} with typed validation and audit logging. */
@Service
public class AppSettingsImpl implements AppSettings {

    private final AppSettingRepository appSettingRepository;
    private final AuditLogService auditLogService;
    private final List<AppSettingValidator> validators;

    public AppSettingsImpl(
        AppSettingRepository appSettingRepository,
        AuditLogService auditLogService,
        List<AppSettingValidator> validators
    ) {
        this.appSettingRepository = appSettingRepository;
        this.auditLogService = auditLogService;
        this.validators = validators == null ? List.of() : List.copyOf(validators);
    }

    @Override
    @Transactional(readOnly = true)
    public List<AppSettingDto> listAll() {
        return appSettingRepository.findAllByOrderBySettingKeyAsc().stream()
            .map(AppSettingsImpl::toDto)
            .toList();
    }

    @Override
    @Transactional
    public AppSettingDto update(String key, UpdateAppSettingRequest request) {
        AppSetting setting = loadByKey(key);
        if (!Objects.equals(request.version(), setting.getVersion())) {
            throw new ConflictException("App setting has changed; reload and try again");
        }
        String normalized = validateAndNormalize(setting.getValueType(), setting.isNullable(), request.value());
        for (AppSettingValidator validator : validators) {
            validator.validate(key, normalized);
        }
        SettingSnapshot before = new SettingSnapshot(setting.getSettingKey(), setting.getSettingValue());
        setting.setSettingValue(normalized);
        AppSetting saved = appSettingRepository.saveAndFlush(setting);
        auditLogService.record(new AuditEvent(
            "sn_core",
            "app_setting",
            saved.getId(),
            AuditAction.SETTING,
            before,
            new SettingSnapshot(saved.getSettingKey(), saved.getSettingValue()),
            null));
        return toDto(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public long getLong(String key) {
        AppSetting setting = requireValue(key, ValueType.INT);
        return Long.parseLong(setting.getSettingValue());
    }

    @Override
    @Transactional(readOnly = true)
    public BigDecimal getDecimal(String key) {
        AppSetting setting = requireValue(key, ValueType.DECIMAL);
        return new BigDecimal(setting.getSettingValue());
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<LocalDate> getDate(String key) {
        AppSetting setting = loadByKey(key);
        if (setting.getValueType() != ValueType.DATE) {
            throw new IllegalStateException("Setting " + key + " is " + setting.getValueType() + ", expected DATE");
        }
        String raw = setting.getSettingValue();
        return (raw == null || raw.isBlank()) ? Optional.empty() : Optional.of(LocalDate.parse(raw));
    }

    @Override
    @Transactional(readOnly = true)
    public String getText(String key) {
        AppSetting setting = loadByKey(key);
        if (setting.getValueType() != ValueType.TEXT) {
            throw new IllegalStateException("Setting " + key + " is " + setting.getValueType() + ", expected TEXT");
        }
        return setting.getSettingValue();
    }

    @Override
    @Transactional(readOnly = true)
    public boolean getBool(String key) {
        AppSetting setting = requireValue(key, ValueType.BOOL);
        return Boolean.parseBoolean(setting.getSettingValue());
    }

    /** Validates and normalizes a raw setting string according to its declared {@link ValueType}. */
    static String validateAndNormalize(ValueType type, boolean nullable, String raw) {
        String trimmed = raw == null ? null : raw.trim();
        if (trimmed == null || trimmed.isEmpty()) {
            if (nullable) {
                return null;
            }
            throw new RuleViolationException("INVALID_VALUE", "Setting value cannot be blank");
        }
        return switch (type) {
            case INT -> {
                try {
                    yield String.valueOf(Long.parseLong(trimmed));
                } catch (NumberFormatException ex) {
                    throw new RuleViolationException("INVALID_VALUE", "Expected integer value, got: " + trimmed);
                }
            }
            case DECIMAL -> {
                try {
                    yield new BigDecimal(trimmed).toPlainString();
                } catch (NumberFormatException ex) {
                    throw new RuleViolationException("INVALID_VALUE", "Expected decimal value, got: " + trimmed);
                }
            }
            case BOOL -> {
                if (!"true".equals(trimmed) && !"false".equals(trimmed)) {
                    throw new RuleViolationException("INVALID_VALUE", "Expected 'true' or 'false', got: " + trimmed);
                }
                yield trimmed;
            }
            case DATE -> {
                try {
                    yield LocalDate.parse(trimmed).toString();
                } catch (DateTimeParseException ex) {
                    throw new RuleViolationException("INVALID_VALUE", "Expected ISO date (YYYY-MM-DD), got: " + trimmed);
                }
            }
            case TEXT -> trimmed;
        };
    }

    private AppSetting loadByKey(String key) {
        return appSettingRepository.findBySettingKey(key)
            .orElseThrow(() -> new NotFoundException("AppSetting", key));
    }

    private AppSetting requireValue(String key, ValueType expected) {
        AppSetting setting = loadByKey(key);
        if (setting.getValueType() != expected) {
            throw new IllegalStateException("Setting " + key + " is " + setting.getValueType() + ", expected " + expected);
        }
        if (setting.getSettingValue() == null || setting.getSettingValue().isBlank()) {
            throw new IllegalStateException("Setting " + key + " has no value configured");
        }
        return setting;
    }

    private static AppSettingDto toDto(AppSetting s) {
        return new AppSettingDto(
            s.getSettingKey(),
            s.getSettingValue(),
            s.getValueType(),
            s.isNullable(),
            s.getDescription(),
            s.getVersion());
    }

    private record SettingSnapshot(String settingKey, String settingValue) {
    }
}
