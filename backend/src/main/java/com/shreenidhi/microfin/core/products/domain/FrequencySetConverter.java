package com.shreenidhi.microfin.core.products.domain;

import com.shreenidhi.microfin.core.products.api.RepaymentFrequency;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Collectors;

/** Converts {@code Set<RepaymentFrequency>} to/from a comma-separated column string. */
@Converter
public class FrequencySetConverter implements AttributeConverter<Set<RepaymentFrequency>, String> {

    @Override
    public String convertToDatabaseColumn(Set<RepaymentFrequency> attribute) {
        if (attribute == null || attribute.isEmpty()) {
            return "";
        }
        return EnumSet.copyOf(attribute).stream()
            .map(Enum::name)
            .collect(Collectors.joining(","));
    }

    @Override
    public Set<RepaymentFrequency> convertToEntityAttribute(String dbData) {
        if (dbData == null || dbData.isBlank()) {
            return EnumSet.noneOf(RepaymentFrequency.class);
        }
        return Arrays.stream(dbData.split(","))
            .map(String::trim)
            .filter(s -> !s.isEmpty())
            .map(RepaymentFrequency::valueOf)
            .collect(Collectors.toCollection(() -> EnumSet.noneOf(RepaymentFrequency.class)));
    }
}
