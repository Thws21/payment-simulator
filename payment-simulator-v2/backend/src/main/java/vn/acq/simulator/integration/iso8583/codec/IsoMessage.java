package vn.acq.simulator.integration.iso8583.codec;

import java.util.*;

// Bản tin bất biến; không tự in PAN, track hoặc dữ liệu bảo mật khi debug.
public record IsoMessage(String mti, Map<Integer,Value> fields, boolean secondaryBitmap) {
    public sealed interface Value permits Text,Binary {}
    public record Text(String value) implements Value {
        public Text { Objects.requireNonNull(value); }
        @Override public String toString(){return "Text[REDACTED]";}
    }
    public static final class Binary implements Value {
        private final byte[] value;
        public Binary(byte[] value){this.value=value.clone();}
        public byte[] value(){return value.clone();}
        @Override public boolean equals(Object o){return o instanceof Binary b && Arrays.equals(value,b.value);}
        @Override public int hashCode(){return Arrays.hashCode(value);}
        @Override public String toString(){return "Binary[REDACTED]";}
    }
    public IsoMessage {
        fields=Collections.unmodifiableMap(new TreeMap<>(fields));
        secondaryBitmap=secondaryBitmap||fields.keySet().stream().anyMatch(n->n>64);
    }
    public String text(int field){return fields.get(field) instanceof Text t?t.value():null;}
    @Override public String toString(){return "IsoMessage[REDACTED]";}
    public static IsoMessage text(String mti,Map<Integer,String> fields,boolean secondary){
        Map<Integer,Value> values=new TreeMap<>();fields.forEach((k,v)->values.put(k,new Text(v)));
        return new IsoMessage(mti,values,secondary);
    }
}
