package com.shreenidhi.microfin.group.collection;

import com.shreenidhi.microfin.common.error.ApiException;
import com.shreenidhi.microfin.common.error.FieldValidationError;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;

/**
 * Wraps an error encountered while validating or posting one loan row in a bulk centre collection,
 * preserving the original HTTP status, error code, and properties while attaching {@code loanId}
 * and {@code loanNumber} so the UI can highlight the offending row when the transaction rolls back.
 */
final class CentreCollectionRowException extends ApiException {

    CentreCollectionRowException(
        HttpStatus status,
        String code,
        String detail,
        List<FieldValidationError> errors,
        Map<String, Object> properties
    ) {
        super(status, code, detail, errors, properties);
    }

    static CentreCollectionRowException forRow(
        HttpStatus status,
        String code,
        String detail,
        Long loanId,
        String loanNumber
    ) {
        return new CentreCollectionRowException(
            status,
            code,
            detail,
            List.of(),
            mergeRowProperties(Map.of(), loanId, loanNumber));
    }

    static CentreCollectionRowException wrap(ApiException ex, Long loanId, String loanNumber) {
        return new CentreCollectionRowException(
            ex.getStatus(),
            ex.getCode(),
            ex.getMessage(),
            ex.getErrors(),
            mergeRowProperties(ex.getProperties(), loanId, loanNumber));
    }

    private static Map<String, Object> mergeRowProperties(
        Map<String, Object> existing,
        Long loanId,
        String loanNumber
    ) {
        Map<String, Object> merged = new LinkedHashMap<>();
        if (existing != null) {
            merged.putAll(existing);
        }
        if (loanId != null) {
            merged.put("loanId", loanId);
        }
        if (loanNumber != null && !loanNumber.isBlank()) {
            merged.put("loanNumber", loanNumber);
        }
        return Map.copyOf(merged);
    }
}
