package vn.acq.simulator.transaction.port;

public record PreparedMessage(byte[] body) {
    public PreparedMessage { body=body.clone(); }
    @Override public byte[] body() { return body.clone(); }
    @Override public String toString() { return "PreparedMessage[redacted]"; }
}
