package vn.acq.simulator.integration.napas;

import vn.acq.simulator.integration.napas.dto.ControlActor;

public interface ControlAuditSink {
    void record(ControlActor actor,String action,String outcome);
}
