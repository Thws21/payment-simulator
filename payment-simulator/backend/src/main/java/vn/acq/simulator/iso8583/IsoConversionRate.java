package vn.acq.simulator.iso8583;

import java.math.BigDecimal;
import java.math.BigInteger;

// Part II §6.2.9/10: chữ số đầu là số chữ số thập phân, bảy số sau là hệ số.
public final class IsoConversionRate {
    public static BigDecimal decode(String value,int field){
        if(value==null||!value.matches("[0-7][0-9]{7}"))throw new CodecException("CONVERSION_RATE",field,0);
        return new BigDecimal(new BigInteger(value.substring(1)),value.charAt(0)-'0');
    }
    private IsoConversionRate(){}
}
