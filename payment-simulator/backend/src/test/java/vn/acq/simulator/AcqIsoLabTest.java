package vn.acq.simulator;

import com.fasterxml.jackson.databind.*;
import java.nio.file.Path;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import vn.acq.simulator.iso8583.*;
import vn.acq.simulator.napas.*;
import vn.acq.simulator.transaction.port.CardWireSource;
import static org.assertj.core.api.Assertions.*;

class AcqIsoLabTest {
    JsonNode vectors()throws Exception{return new ObjectMapper().readTree(Path.of("../test-vectors/acq-iso-lab-v1.json").toFile());}
    @Test void sharedGoldenFramesAndBuilders()throws Exception{
        var codec=new NapasCodec();var v=vectors();
        var settings=new HashMap<String,Object>(Map.of("requiresPin",false,"requiresMac",false,"mcc","5999","acquiringInstitutionId","999999","acceptorLocation","ACQ TEST BANK          HANOI         VNM"));
        for(int i=0;i<v.size();i++){
            var m=NapasCodecTest.message(v.get(i));var frame=HexFormat.of().parseHex(v.get(i).path("frameHex").asText());
            assertThat(codec.encodeFrame(m)).isEqualTo(frame);assertThat(codec.decodeFrame(frame)).isEqualTo(m);
            if(i%2==0){
                var snapshot=Map.<String,Object>of("terminal",Map.of("communicationCode",m.text(41)),"merchant",Map.of("communicationCode",m.text(42)));
                String type=switch(i){case 2->"CASH";case 4->"BALANCE_INQUIRY";case 6->"REVERSAL";default->"RETAIL";};
                var request=AcqIsoLabProfile.request(settings,snapshot,new CardWireSource.Card(m.text(2),m.text(14),m.text(35)),type,i==4?0:150000,i==6?7:6,Instant.parse(i==6?"2026-10-19T03:33:18Z":"2026-10-19T03:33:17Z"),i==6?NapasCodecTest.message(v.get(2)):null);
                assertThat(request).isEqualTo(m);AcqIsoLabProfile.validateResponse(m,NapasCodecTest.message(v.get(i+1)));
                var correlation=new NapasCorrelation("iso-lab-test-secret-only");
                var result=correlation.validate(Map.of("verification",correlation.prepare(m,true)),NapasCodecTest.message(v.get(i+1)));
                assertThat(result.get(i==6?"reversalOutcome":"businessOutcome")).isEqualTo(i==6?"ACKNOWLEDGED":"APPROVED");
                assertThat(correlation.key(m)).startsWith(i==6?"0430|":"0210|");
            }
        }
    }
    @Test void invalidBalanceDataDoesNotInvalidateFinancialResponse()throws Exception{
        var v=vectors();var request=NapasCodecTest.message(v.get(4));var good=NapasCodecTest.message(v.get(5));
        for(String value:List.of("INVALID","0".repeat(40),"0002840C0002500000000001840C000300000000","0002704CE000000000000001704CE00000000000")){
            var fields=new TreeMap<>(good.fields());fields.put(54,new IsoMessage.Text(value));
            var response=new IsoMessage(good.mti(),fields,true);AcqIsoLabProfile.validateResponse(request,response);
            var result=new NapasCorrelation("test-secret").validate(Map.of("verification",new NapasCorrelation("test-secret").prepare(request,true)),response);
            assertThat(result.get("businessOutcome")).isEqualTo("APPROVED");assertThat(new vn.acq.simulator.balance.MockBalanceReader().read(result).observations()).isEmpty();
        }
    }
    @Test void processingCodeAndMtiEchoAreMandatory()throws Exception{
        var v=vectors();var req=NapasCodecTest.message(v.get(6));var res=NapasCodecTest.message(v.get(7));
        assertThatThrownBy(()->AcqIsoLabProfile.validateResponse(req,new IsoMessage("0210",res.fields(),true))).isInstanceOf(IllegalArgumentException.class);
        var fields=new TreeMap<>(res.fields());fields.put(3,new IsoMessage.Text("000000"));
        assertThatThrownBy(()->AcqIsoLabProfile.validateResponse(req,new IsoMessage("0430",fields,true))).isInstanceOf(IllegalArgumentException.class);
    }
}
