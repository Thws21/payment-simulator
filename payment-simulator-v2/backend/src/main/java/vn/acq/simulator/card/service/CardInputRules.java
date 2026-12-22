package vn.acq.simulator.card.service;

import java.time.Clock;
import java.time.YearMonth;
import java.time.ZoneOffset;
import vn.acq.simulator.card.dto.TestCardRequest;
import vn.acq.simulator.common.api.*;

final class CardInputRules {
    private CardInputRules() {}
    static void validate(TestCardRequest data,Clock clock) {
        InputRules.matches(data.pan(),"[0-9]{16}|[0-9]{19}");InputRules.matches(data.expiryYymm(),"[0-9]{4}");
        int sum=0;
        for(int i=0;i<data.pan().length();i++) {
            int digit=data.pan().charAt(i)-'0';if((data.pan().length()-i)%2==0) { digit*=2;if(digit>9) digit-=9; }sum+=digit;
        }
        if(sum%10!=0) throw new ApiException("INVALID_REQUEST");
        try {
            YearMonth expiry=YearMonth.of(2000+Integer.parseInt(data.expiryYymm().substring(0,2)),Integer.parseInt(data.expiryYymm().substring(2)));
            if(expiry.isBefore(YearMonth.now(clock.withZone(ZoneOffset.UTC)))) throw new IllegalArgumentException();
        } catch(RuntimeException error) { throw new ApiException("INVALID_REQUEST"); }
        if(data.track2()==null || data.track2().length()>37 || !data.track2().matches("[0-9]{16,19}=[0-9]{7,}")
                || !data.track2().startsWith(data.pan()+"="+data.expiryYymm())) throw new ApiException("TEST_CARD_DATA_MISMATCH");
    }
}
