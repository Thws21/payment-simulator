package vn.acq.simulator.transaction.port;

import java.util.Map;

// Port là hợp đồng Java nội bộ: lifecycle không phụ thuộc codec hoặc socket cụ thể.
public interface RetailTransport {
    Map<String,Object> prepare(Map<String,Object> settings,long amount,String currency,long reference);
    Map<String,Object> exchange(Map<String,Object> settings,Map<String,Object> prepared,Runnable written) throws Failure;
    final class Failure extends Exception {
        public final boolean notSent;
        public final String code;
        public Failure(boolean notSent,String code,Exception cause){super(code,cause);this.notSent=notSent;this.code=code;}
    }
}
