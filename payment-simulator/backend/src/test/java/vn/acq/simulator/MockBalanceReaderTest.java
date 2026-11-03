package vn.acq.simulator;
import java.util.*;
import org.junit.jupiter.api.Test;
import vn.acq.simulator.balance.MockBalanceReader;
import static org.assertj.core.api.Assertions.*;

class MockBalanceReaderTest {
    final MockBalanceReader reader=new MockBalanceReader();
    @Test void signedAmountsAreParsedWithoutFloatingPoint(){
        var result=reader.read(Map.of("businessOutcome","APPROVED","additionalAmounts","0002704D0002500000000001704C000300000000"));
        assertThat(result.status()).isEqualTo("VALID");assertThat(result.observations().getFirst().amountMinor()).isEqualTo(-2500000);
    }
    @Test void zeroFillOnFailureNeverCreatesZeroBalance(){
        assertThat(reader.read(Map.of("businessOutcome","DECLINED","additionalAmounts","0".repeat(40))).observations()).isEmpty();
        assertThat(reader.read(Map.of("businessOutcome","APPROVED","additionalAmounts","0".repeat(40))).status()).isEqualTo("INVALID");
    }
    @Test void invalidCurrencySignTypeFractionAndMissingAreNotAccepted(){
        String valid="0002704C0002500000000001704C000300000000";
        for(String value:List.of("",valid.substring(1),valid.replace("704","840"),valid.replace('C','X'),valid.substring(20)+valid.substring(0,20),valid.substring(0,19)+"1"+valid.substring(20)))
            assertThat(reader.read(Map.of("businessOutcome","APPROVED","additionalAmounts",value)).status()).isEqualTo("INVALID");
    }
}
