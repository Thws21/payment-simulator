package vn.acq.simulator.transaction.port;

import java.util.Map;
import java.util.UUID;

// Port là hợp đồng Java nội bộ: lifecycle không phụ thuộc codec hoặc socket cụ thể.
public interface ExecutionTransport {
    // Response giữ dữ liệu wire trong bộ nhớ chỉ trong lúc kiểm tra; trace luôn đã lọc.
    interface Incoming {
        String correlationKey();
        java.time.Instant receivedAt();
        Map<String,Object> trace();
        Map<String,Object> validate(Map<String,Object> prepared);
    }
    interface Receiver {
        void receive(UUID connectionVersion, Incoming incoming);
        void disconnected(UUID connectionVersion);
    }
    default boolean persistent(Map<String,Object> settings){return Boolean.TRUE.equals(settings.get("persistent"));}
    // Kiểm tra metadata trước khi cấp reference bền vững; adapter không được I/O tại đây.
    default void validatePreparation(Map<String,Object> settings){}
    default void connect(UUID version,Map<String,Object> settings,Receiver receiver){}
    default void send(UUID version,Map<String,Object> settings,Map<String,Object> prepared,Runnable starting,Runnable written)throws Failure{
        throw new Failure(true,"PERSISTENT_UNSUPPORTED",null);
    }
    default Map<String,Object> prepareExecution(Map<String,Object> settings,Map<String,Object> execution,Map<String,Object> snapshot,long reference,java.time.Instant instant){
        return prepare(settings,((Number)execution.get("amount_minor")).longValue(),execution.get("currency").toString(),reference);
    }
    @SuppressWarnings("unchecked")
    default Map<String,Object> outboundTrace(Map<String,Object> prepared){
        return prepared.containsKey("trace")?(Map<String,Object>)prepared.get("trace"):prepared;
    }
    Map<String,Object> prepare(Map<String,Object> settings,long amount,String currency,long reference);
    Map<String,Object> exchange(Map<String,Object> settings,Map<String,Object> prepared,Runnable written) throws Failure;
    final class Failure extends Exception {
        public final boolean notSent;
        public final String code;
        public Failure(boolean notSent,String code,Exception cause){super(code,cause);this.notSent=notSent;this.code=code;}
    }
}
