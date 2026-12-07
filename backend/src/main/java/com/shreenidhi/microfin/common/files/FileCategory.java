package com.shreenidhi.microfin.common.files;

import java.util.Locale;

/** Categories of stored files; determines the root folder prefix inside a file store. */
public enum FileCategory {
    CUSTOMER_DOCUMENT,
    MEMBER_DOCUMENT,
    LOAN_DOCUMENT,
    REPORT_EXPORT,
    OTHER;

    public String folderName() {
        return name().toLowerCase(Locale.ROOT);
    }
}

