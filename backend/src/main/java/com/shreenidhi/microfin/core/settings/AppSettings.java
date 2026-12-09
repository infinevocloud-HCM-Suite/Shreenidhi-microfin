package com.shreenidhi.microfin.core.settings;

import com.shreenidhi.microfin.core.settings.api.AppSettingDto;
import com.shreenidhi.microfin.core.settings.api.UpdateAppSettingRequest;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** Typed global application settings contract for all modules. */
public interface AppSettings {

    List<AppSettingDto> listAll();

    AppSettingDto update(String key, UpdateAppSettingRequest request);

    long getLong(String key);

    BigDecimal getDecimal(String key);

    Optional<LocalDate> getDate(String key);

    String getText(String key);

    boolean getBool(String key);
}
