package com.shreenidhi.microfin.core.pipeline;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.core.pipeline.domain.Stage;
import com.shreenidhi.microfin.core.pipeline.domain.StageRepository;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link StageList} ordering, inactive-stage skipping, and startup validation (U1–U3). */
class StageListTest {

    private final StageRepository stageRepository = mock(StageRepository.class);
    private final StageList stageList = new StageList(stageRepository);

    @Test // U1
    void computesNextStageForBusinessAndGroupLists() {
        List<Stage> business = businessStages(true);
        List<Stage> group = groupStages();

        when(stageRepository.findByLoanTypeOrderBySortOrderAsc(LoanType.BUSINESS)).thenReturn(business);
        when(stageRepository.findByLoanTypeOrderBySortOrderAsc(LoanType.GROUP)).thenReturn(group);
        for (Stage s : business) {
            when(stageRepository.findByLoanTypeAndCode(LoanType.BUSINESS, s.getCode())).thenReturn(Optional.of(s));
        }
        for (Stage s : group) {
            when(stageRepository.findByLoanTypeAndCode(LoanType.GROUP, s.getCode())).thenReturn(Optional.of(s));
        }

        assertThat(stageList.next(LoanType.BUSINESS, "APPLY")).get().extracting("code").isEqualTo("DOCUMENTS");
        assertThat(stageList.next(LoanType.BUSINESS, "DOCUMENTS")).get().extracting("code").isEqualTo("TELE_VERIFICATION");
        assertThat(stageList.next(LoanType.BUSINESS, "TELE_VERIFICATION")).get().extracting("code").isEqualTo("FEE");
        assertThat(stageList.next(LoanType.BUSINESS, "FEE")).get().extracting("code").isEqualTo("SHOP_VERIFICATION");
        assertThat(stageList.next(LoanType.BUSINESS, "SHOP_VERIFICATION")).get().extracting("code").isEqualTo("DISBURSEMENT");
        assertThat(stageList.next(LoanType.BUSINESS, "DISBURSEMENT")).isEmpty();

        assertThat(stageList.next(LoanType.GROUP, "FEE")).get().extracting("code").isEqualTo("DISBURSEMENT");
    }

    @Test // U2
    void skipsInactiveStageWhenFindingNext() {
        List<Stage> business = businessStages(false);
        when(stageRepository.findByLoanTypeOrderBySortOrderAsc(LoanType.BUSINESS)).thenReturn(business);
        for (Stage s : business) {
            when(stageRepository.findByLoanTypeAndCode(LoanType.BUSINESS, s.getCode())).thenReturn(Optional.of(s));
        }

        assertThat(stageList.next(LoanType.BUSINESS, "DOCUMENTS")).get().extracting("code").isEqualTo("FEE");
    }

    @Test // U3
    void rejectsStageListsNotStartingWithApplyOrEndingWithDisbursement() {
        List<Stage> missingApply = List.of(
            stage(LoanType.GROUP, "DOCUMENTS", 20, false, true),
            stage(LoanType.GROUP, "DISBURSEMENT", 60, true, true));
        assertThatThrownBy(() -> StageList.validateStages(LoanType.GROUP, missingApply))
            .isInstanceOf(IllegalStateException.class);

        List<Stage> missingDisbursement = List.of(
            stage(LoanType.GROUP, "APPLY", 10, false, true),
            stage(LoanType.GROUP, "FEE", 40, true, true));
        assertThatThrownBy(() -> StageList.validateStages(LoanType.GROUP, missingDisbursement))
            .isInstanceOf(IllegalStateException.class);
    }

    static List<Stage> businessStages(boolean teleActive) {
        return List.of(
            stage(LoanType.BUSINESS, "APPLY", 10, false, true),
            stage(LoanType.BUSINESS, "DOCUMENTS", 20, false, true),
            stage(LoanType.BUSINESS, "TELE_VERIFICATION", 30, false, teleActive),
            stage(LoanType.BUSINESS, "FEE", 40, true, true),
            stage(LoanType.BUSINESS, "SHOP_VERIFICATION", 50, false, true),
            stage(LoanType.BUSINESS, "DISBURSEMENT", 60, true, true));
    }

    static List<Stage> groupStages() {
        return List.of(
            stage(LoanType.GROUP, "APPLY", 10, false, true),
            stage(LoanType.GROUP, "DOCUMENTS", 20, false, true),
            stage(LoanType.GROUP, "TELE_VERIFICATION", 30, false, true),
            stage(LoanType.GROUP, "FEE", 40, true, true),
            stage(LoanType.GROUP, "DISBURSEMENT", 60, true, true));
    }

    private static Stage stage(LoanType type, String code, int order, boolean barrier, boolean active) {
        Stage s = new Stage();
        s.setLoanType(type);
        s.setCode(code);
        s.setName(code);
        s.setSortOrder(order);
        s.setSendBackBarrier(barrier);
        s.setPermissionCode("pipeline." + code.toLowerCase() + ".act");
        s.setActive(active);
        return s;
    }
}
