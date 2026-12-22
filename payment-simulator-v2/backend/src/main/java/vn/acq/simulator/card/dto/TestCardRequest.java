package vn.acq.simulator.card.dto;

import vn.acq.simulator.common.api.InputRules;

public record TestCardRequest(String name,String pan,String expiryYymm,String track2,Boolean active) {
    public TestCardRequest { if(name!=null) name=InputRules.requiredText(name,200); }
    public boolean hasPayload() { return pan!=null || expiryYymm!=null || track2!=null; }
    @Override public String toString() { return "TestCardRequest[redacted]"; }
}
