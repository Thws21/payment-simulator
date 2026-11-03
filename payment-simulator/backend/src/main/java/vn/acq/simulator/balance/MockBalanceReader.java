package vn.acq.simulator.balance;

import java.util.*;
import org.springframework.stereotype.Component;
import vn.acq.simulator.transaction.port.BalanceResponseReader;

/** Dữ liệu số dư do mock ISS trả; không tự tính số dư tại ACQ. */
@Component
public class MockBalanceReader implements BalanceResponseReader {
    public Result read(Map<String,Object> response){
        if(!"APPROVED".equals(response.get("businessOutcome")))return new Result("NOT_AVAILABLE",List.of());
        String value=Objects.toString(response.get("additionalAmounts"),"");
        if(value.length()!=40)return new Result("INVALID",List.of());
        var result=new ArrayList<Observation>();
        for(int i=0;i<2;i++){
            String block=value.substring(i*20,(i+1)*20);
            if(!block.matches("00"+(i==0?"02":"01")+"704[CD](?:[0-9]{12}|E00000000000)"))return new Result("INVALID",List.of());
            if(block.charAt(8)=='E')return new Result("OVERFLOW",List.of());
            long wire=Long.parseLong(block.substring(8));
            if(wire%100!=0)return new Result("INVALID",List.of());
            result.add(new Observation(i==0?"AVAILABLE":"LEDGER","VND",(block.charAt(7)=='D'?-1:1)*(wire/100)));
        }
        return new Result("VALID",List.copyOf(result));
    }
}
