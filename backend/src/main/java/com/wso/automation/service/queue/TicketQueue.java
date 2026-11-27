package com.wso.automation.service.queue;

import com.wso.automation.model.Records.Work;

public interface TicketQueue {
    void publish(Work work);
}
