package com.shreenidhi.microfin.business.applications;

import com.shreenidhi.microfin.business.applications.domain.BusinessApplication;
import com.shreenidhi.microfin.business.applications.domain.BusinessApplicationRepository;
import com.shreenidhi.microfin.business.applications.domain.Guarantor;
import com.shreenidhi.microfin.business.applications.domain.GuarantorRepository;
import com.shreenidhi.microfin.common.error.NotFoundException;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read and lock port exposed to {@code T-35} (disbursement) and {@code T-52} (document/tele verification). */
@Service
@RequiredArgsConstructor
public class BusinessApplicationReadService {

    private final BusinessApplicationRepository applicationRepository;
    private final GuarantorRepository guarantorRepository;

    @Transactional
    public BusinessApplication lock(Long applicationId) {
        return applicationRepository.findByIdForUpdate(applicationId)
            .orElseThrow(() -> new NotFoundException("BusinessApplication", applicationId));
    }

    @Transactional(readOnly = true)
    public BusinessApplication get(Long applicationId) {
        return applicationRepository.findById(applicationId)
            .orElseThrow(() -> new NotFoundException("BusinessApplication", applicationId));
    }

    @Transactional(readOnly = true)
    public List<Guarantor> activeGuarantors(Long applicationId) {
        return guarantorRepository.findByApplicationIdAndActiveTrueOrderBySeqNoAsc(applicationId);
    }
}
