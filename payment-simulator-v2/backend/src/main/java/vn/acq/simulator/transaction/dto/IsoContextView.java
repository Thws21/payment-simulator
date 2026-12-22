package vn.acq.simulator.transaction.dto;

public record IsoContextView(String profile,String acquirerId,String stan,String rrn,String mti,String processingCode,
    String transmissionDateTime,String localTime,String localDate,int responseTimeoutMs) {}
