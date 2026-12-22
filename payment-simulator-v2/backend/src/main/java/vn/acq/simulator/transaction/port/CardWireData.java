package vn.acq.simulator.transaction.port;

import com.fasterxml.jackson.annotation.JsonIgnoreType;

/** Dữ liệu nội bộ chỉ dành cho codec; không dùng làm response hoặc log. */
@JsonIgnoreType
public final class CardWireData {
    private final String pan;
    private final String expiryYymm;
    private final String track2;
    public CardWireData(String pan,String expiryYymm,String track2) { this.pan=pan;this.expiryYymm=expiryYymm;this.track2=track2; }
    public String pan() { return pan; }
    public String expiryYymm() { return expiryYymm; }
    public String track2() { return track2; }
    @Override public String toString() { return "CardWireData[redacted]"; }
}
