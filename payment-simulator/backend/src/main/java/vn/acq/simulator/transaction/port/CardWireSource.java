package vn.acq.simulator.transaction.port;

import java.util.UUID;

// Chỉ adapter protocol sử dụng; dữ liệu rõ không được đưa vào lifecycle hoặc API.
public interface CardWireSource {
    record Card(String pan,String expiry,String track2) {
        @Override public String toString(){return "Card[REDACTED]";}
    }
    Card forExecution(UUID executionId);
}
