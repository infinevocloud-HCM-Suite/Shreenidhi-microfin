package com.shreenidhi.microfin.business.applications.api;

import com.shreenidhi.microfin.core.products.api.DocumentAppliesTo;
import java.util.List;

/** Product checklist item paired with matching active files for the applicant or a guarantor. */
public record ChecklistItemView(
    String documentType,
    DocumentAppliesTo appliesTo,
    boolean mandatory,
    Long guarantorId,
    Integer guarantorSeqNo,
    String guarantorName,
    boolean satisfied,
    List<ChecklistFileView> files
) {
}
