package vn.acq.simulator.transaction.port;
import java.util.*;
public interface BalanceResponseReader {
    record Observation(String type,String currency,long amountMinor){}
    record Result(String status,List<Observation> observations){}
    Result read(Map<String,Object> response);
}
