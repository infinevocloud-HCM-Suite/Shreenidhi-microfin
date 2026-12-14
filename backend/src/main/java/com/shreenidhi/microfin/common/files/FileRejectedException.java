package com.shreenidhi.microfin.common.files;

import com.shreenidhi.microfin.common.error.ApiException;
import org.springframework.http.HttpStatus;

/** Thrown when an uploaded file or signed link violates T-25 upload/link rules. */
public class FileRejectedException extends ApiException {

    public FileRejectedException(String code, HttpStatus status) {
        this(code, status, code);
    }

    public FileRejectedException(String code, HttpStatus status, String detail) {
        super(status, code, detail);
    }
}
