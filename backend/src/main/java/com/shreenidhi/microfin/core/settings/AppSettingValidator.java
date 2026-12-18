package com.shreenidhi.microfin.core.settings;

/** Extension hook invoked by {@link AppSettings#update} after type normalization to enforce domain ranges. */
public interface AppSettingValidator {

    void validate(String key, String normalizedValue);
}
