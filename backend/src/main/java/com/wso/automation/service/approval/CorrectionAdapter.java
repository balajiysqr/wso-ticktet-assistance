package com.wso.automation.service.approval;

import com.wso.automation.model.Records.Ticket;

public interface CorrectionAdapter {
    boolean revalidate(Ticket ticket);
    void apply(Ticket ticket);
    boolean verifyAccess(Ticket ticket);
}
