package vn.acq.simulator.transaction.port;

public interface TransactionTransport {
    enum WriteState { NOT_SENT,WRITTEN,SENT_UNKNOWN }
    record WriteEvidence(WriteState state,int bytesWritten,String code) {}
    WriteEvidence send(PreparedMessage message,SendCallbacks callbacks);
}
