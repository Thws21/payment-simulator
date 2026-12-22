package vn.acq.simulator.transaction.port;

public interface SendCallbacks {
    void beforeWrite();
    void afterWrite();
}
