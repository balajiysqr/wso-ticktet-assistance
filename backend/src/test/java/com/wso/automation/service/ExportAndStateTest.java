package com.wso.automation.service;

import com.wso.automation.model.Status;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class ExportAndStateTest {
    @Test
    void doesNotExportFormulaPrefixesAsExecutableCells() {
        assertThat(Reports.safe("=1+1")).isEqualTo("'=1+1");
        assertThat(Reports.safe("  @SUM(A1)")).isEqualTo("'  @SUM(A1)");
        assertThat(Reports.safe("\tformula")).isEqualTo("'\tformula");
        assertThat(Reports.safe("INC0001")).isEqualTo("INC0001");
    }

    @Test
    void hasNoDirectPathFromProcessingToCorrectionOrAccessVerification() {
        assertThat(Status.QUEUED.allows(Status.CORRECTION_APPLIED)).isFalse();
        assertThat(Status.COMPLETED.allows(Status.VERIFIED)).isFalse();
        assertThat(Status.AWAITING_APPROVAL.allows(Status.REJECTED)).isTrue();
        assertThat(Status.VERIFICATION_PENDING.allows(Status.VERIFIED)).isTrue();
    }
}
