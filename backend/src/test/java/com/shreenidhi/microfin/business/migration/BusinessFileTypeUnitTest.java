package com.shreenidhi.microfin.business.migration;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.business.migration.BusinessFileCopySupport.MappedLoanFileType;
import org.junit.jupiter.api.Test;

class BusinessFileTypeUnitTest {

    @Test
    void mapsApplicantAndGuarantorLegacyTypes() {
        assertThat(BusinessFileCopySupport.mapLoanFileType("BORROWER_PHOTO"))
            .isEqualTo(new MappedLoanFileType(null, "PHOTO"));
        assertThat(BusinessFileCopySupport.mapLoanFileType("AADHAR"))
            .isEqualTo(new MappedLoanFileType(null, "AADHAAR"));
        assertThat(BusinessFileCopySupport.mapLoanFileType("ADDRESS_PROOF_FILE"))
            .isEqualTo(new MappedLoanFileType(null, "ADDRESS_PROOF"));
        assertThat(BusinessFileCopySupport.mapLoanFileType("SIGNED_CHEQUES"))
            .isEqualTo(new MappedLoanFileType(null, "CHEQUE"));
        assertThat(BusinessFileCopySupport.mapLoanFileType("BUSINESS_PROOF_FILE"))
            .isEqualTo(new MappedLoanFileType(null, "OTHER"));
        assertThat(BusinessFileCopySupport.mapLoanFileType("GUARANTOR1_AADHAR"))
            .isEqualTo(new MappedLoanFileType(1, "AADHAAR"));
        assertThat(BusinessFileCopySupport.mapLoanFileType("GUARANTOR2_SIGNATURE"))
            .isEqualTo(new MappedLoanFileType(2, "SIGNATURE"));
        assertThat(BusinessFileCopySupport.mapLoanFileType("UNKNOWN_XYZ")).isNull();
        // only the legacy FileType values of the rule-12 table are mapped
        assertThat(BusinessFileCopySupport.mapLoanFileType("GUARANTOR1_PHOTO")).isNull();
        assertThat(BusinessFileCopySupport.mapLoanFileType("PHOTO")).isNull();
    }

    @Test
    void mapsShopVerificationTypes() {
        assertThat(BusinessFileCopySupport.mapShopFileType("SHOP_FRONT_PHOTO")).isEqualTo("SHOP_FRONT");
        assertThat(BusinessFileCopySupport.mapShopFileType("SHOP_INTERIOR_PHOTO")).isEqualTo("SHOP_INSIDE");
        assertThat(BusinessFileCopySupport.mapShopFileType("SHOP_INSIDE_PHOTO")).isEqualTo("SHOP_INSIDE");
        // Rule 15: an unknown or blank shop type is skipped and listed, never defaulted
        assertThat(BusinessFileCopySupport.mapShopFileType("OTHER_PHOTO")).isNull();
        assertThat(BusinessFileCopySupport.mapShopFileType("")).isNull();
        assertThat(BusinessFileCopySupport.mapShopFileType(null)).isNull();
    }
}
