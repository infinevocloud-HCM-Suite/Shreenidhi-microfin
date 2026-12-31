package com.shreenidhi.microfin.group.applications;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.core.pipeline.ApplicationStatus;
import com.shreenidhi.microfin.core.pipeline.StageChange;
import com.shreenidhi.microfin.core.pipeline.StageEventKind;
import com.shreenidhi.microfin.core.pipeline.StageStatus;
import com.shreenidhi.microfin.group.applications.domain.GroupApplication;
import com.shreenidhi.microfin.group.applications.domain.GroupApplicationRepository;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** Unit tests U5 for {@link GroupStageSubjectPort}. */
class GroupStageSubjectPortTest {

    private final GroupApplicationRepository repository = mock(GroupApplicationRepository.class);
    private final GroupStageSubjectPort port = new GroupStageSubjectPort(repository);

    @Test
    void allowsGenericCommandsRespectsStageAndKind() {
        assertThat(port.allowsGenericCommands("DOCUMENTS")).isFalse();
        assertThat(port.allowsGenericCommands("TELE_VERIFICATION")).isFalse();
        assertThat(port.allowsGenericCommands("FEE")).isTrue();
        assertThat(port.allowsGenericCommands("DISBURSEMENT")).isTrue();

        assertThat(port.allowsGenericCommands("FEE", StageEventKind.REJECT)).isFalse();
        assertThat(port.allowsGenericCommands("DISBURSEMENT", StageEventKind.REJECT)).isFalse();
        assertThat(port.allowsGenericCommands("FEE", StageEventKind.SEND_BACK)).isTrue();
        assertThat(port.allowsGenericCommands("DISBURSEMENT", StageEventKind.SEND_BACK)).isTrue();
    }

    @Test
    void applyWritesEngineColumnsAndFlushes() {
        GroupApplication app = new GroupApplication();
        app.setId(7L);
        when(repository.findById(7L)).thenReturn(Optional.of(app));

        port.apply(7L, new StageChange("FEE", StageStatus.PENDING, ApplicationStatus.IN_PROGRESS, null));

        assertThat(app.getCurrentStage()).isEqualTo("FEE");
        assertThat(app.getStageStatus()).isEqualTo(StageStatus.PENDING);
        assertThat(app.getStatus()).isEqualTo(ApplicationStatus.IN_PROGRESS);
        assertThat(app.getRejectionReason()).isNull();
        verify(repository).saveAndFlush(app);
    }
}
