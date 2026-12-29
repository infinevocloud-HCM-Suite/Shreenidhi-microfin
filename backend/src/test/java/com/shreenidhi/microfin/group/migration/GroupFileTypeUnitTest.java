package com.shreenidhi.microfin.group.migration;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class GroupFileTypeUnitTest {

    @Test
    void mapsGroupFileTypesAndDocumentStatuses() {
        assertThat(GroupFileCopySupport.mapGroupFileType("MEMBER_PHOTO")).isEqualTo("PHOTO");
        assertThat(GroupFileCopySupport.mapGroupFileType("NOMINEE_AADHAR")).isEqualTo("AADHAAR");
        assertThat(GroupFileCopySupport.mapGroupFileType("MEMBER_PAN")).isEqualTo("PAN");
        assertThat(GroupFileCopySupport.mapGroupFileType("MEMBER_OTHER")).isEqualTo("OTHER");

        assertThat(GroupFileCopySupport.resolveOwner(null, "NOMINEE_PHOTO")).isEqualTo("NOMINEE");
        assertThat(GroupFileCopySupport.resolveOwner(null, "MEMBER_PHOTO")).isEqualTo("MEMBER");

        assertThat(GroupFileCopySupport.mapDocStatus("VERIFIED")).isEqualTo("OK");
        assertThat(GroupFileCopySupport.mapDocStatus("REJECTED")).isEqualTo("REJECTED");
        assertThat(GroupFileCopySupport.mapDocStatus("PENDING")).isEqualTo("PENDING");
    }
}
