package vn.acq.simulator.integration.napas;

import org.springframework.stereotype.Component;
import vn.acq.simulator.transaction.port.ConnectionReadiness;

@Component
public class NapasReadiness implements ConnectionReadiness {
    private final NapasConnectionManager manager;
    public NapasReadiness(NapasConnectionManager manager) { this.manager=manager; }
    @Override public boolean ready() { return manager.ready(); }
}
