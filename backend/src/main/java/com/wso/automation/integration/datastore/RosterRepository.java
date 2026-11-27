package com.wso.automation.integration.datastore;

import com.wso.automation.model.Records.*;
import java.util.List;

public interface RosterRepository {
    List<InvestigationEvidence> lookup(String identity, String environment, Role role);
}
