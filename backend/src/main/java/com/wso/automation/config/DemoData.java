package com.wso.automation.config;

import com.wso.automation.integration.servicenow.ServiceNowIntegration;
import com.wso.automation.model.Records.TicketEvent;
import com.wso.automation.service.queue.TicketDispatch;
import java.time.*;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;

@Configuration
@ConditionalOnProperty(name = "wso.mode", havingValue = "local")
public class DemoData {
    @Bean
    @ConditionalOnProperty(name = "wso.seed-demo", havingValue = "true")
    ApplicationRunner demo(TicketDispatch dispatch, ServiceNowIntegration serviceNow, Settings settings) {
        return args -> {
            enqueue(dispatch, serviceNow, settings, 1, "Supervisor access denied", "demo-supervisor", "PROD");
            enqueue(dispatch, serviceNow, settings, 2, "Agent access denied", "demo-agent", "UAT");
            enqueue(dispatch, serviceNow, settings, 3, "Agent access denied after roster update", "demo-mapping", "PROD");
            enqueue(dispatch, serviceNow, settings, 4, "Supervisor access denied; missing identity", null, "UAT");
            enqueue(dispatch, serviceNow, settings, 5, "Agent new access request", "demo-agent", "PROD");
            enqueue(dispatch, serviceNow, settings, 6, "Agent role elevation", "demo-agent", "UAT");
            enqueue(dispatch, serviceNow, settings, 7, "Supervisor access denied", "demo-timeout", "PROD");
            enqueue(dispatch, serviceNow, settings, 8, "Agent access denied", "demo-datastore-timeout", "UAT");
            enqueue(dispatch, serviceNow, settings, 9, "Access issue needs clarification", "demo-other", "PROD");
            enqueue(dispatch, serviceNow, settings, 3, "Agent access denied after roster update", "demo-mapping", "PROD");
        };
    }

    private static void enqueue(TicketDispatch dispatch, ServiceNowIntegration serviceNow, Settings settings, int no,
                                String title, String identity, String preferredEnvironment) {
        String env = settings.environments().contains(preferredEnvironment) ? preferredEnvironment
            : settings.environments().iterator().next();
        Instant now = Instant.now();
        TicketEvent event = new TicketEvent("demo-" + no, "INC%07d".formatted(100 + no), title, title + ".",
            identity, settings.assignmentGroups().iterator().next(), env, now.minusSeconds(60L * no), now, 1L);
        dispatch.accept(serviceNow.validate(event));
    }
}
