package vn.acq.simulator.user.dto;

import vn.acq.simulator.common.api.InputRules;

public record UpdateTesterRequest(String displayName) {
    public UpdateTesterRequest { displayName=InputRules.requiredText(displayName,100); }
}
