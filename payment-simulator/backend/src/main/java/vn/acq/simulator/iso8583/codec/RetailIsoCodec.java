package vn.acq.simulator.iso8583.codec;



import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.*;

// Codec nhỏ dành riêng cho bài thử TCP, không thay thế bộ đặc tả NAPAS đầy đủ.
public final class RetailIsoCodec {
    private static final Map<Integer,Integer> WIDTHS=Map.of(3,6,4,12,7,10,11,6,37,12,39,2,49,3);
    public record Message(String mti, Map<Integer,String> fields) {}

    public static Message request(long amountVnd, long reference) {
        if(amountVnd<1 || amountVnd>9_999_999_999L) throw new IllegalArgumentException("LAB_AMOUNT_RANGE");
        // Database giữ số đồng VND; profile wire của bài thử dùng hai chữ số thập phân ngầm.
        return new Message("0200",Map.of(3,"000000",4,String.format(Locale.ROOT,"%012d",amountVnd*100),
            7,DateTimeFormatter.ofPattern("MMddHHmmss").withZone(ZoneOffset.UTC).format(Instant.now()),
            11,String.format(Locale.ROOT,"%06d",reference%1_000_000),
            37,String.format(Locale.ROOT,"%012d",reference),49,"704"));
    }

    public static byte[] pack(Message message) {
        long bitmap=0;
        var body=new StringBuilder();
        for(var entry:new TreeMap<>(message.fields()).entrySet()){
            Integer width=WIDTHS.get(entry.getKey());
            if(width==null || !entry.getValue().matches("[0-9]{"+width+"}")) throw new IllegalArgumentException("LAB_FIELD");
            bitmap|=1L<<(64-entry.getKey());
            body.append(entry.getValue());
        }
        String payload=message.mti()+String.format(Locale.ROOT,"%016X",bitmap)+body;
        return (String.format(Locale.ROOT,"%04d",payload.length())+payload).getBytes(StandardCharsets.US_ASCII);
    }

    public static Message unpack(byte[] body) {
        String text=new String(body,StandardCharsets.US_ASCII);
        if(text.length()<20 || !text.substring(0,4).matches("[0-9]{4}") ||
            !text.substring(4,20).matches("[0-9A-Fa-f]{16}")) throw new IllegalArgumentException("LAB_FRAME");
        long bitmap=Long.parseUnsignedLong(text.substring(4,20),16);
        int cursor=20;
        Map<Integer,String> fields=new TreeMap<>();
        for(int field=1;field<=64;field++){
            if((bitmap & (1L<<(64-field)))==0)continue;
            Integer width=WIDTHS.get(field);
            if(width==null || cursor+width>text.length())throw new IllegalArgumentException("LAB_UNSUPPORTED_FIELD");
            String value=text.substring(cursor,cursor+width);
            if(!value.matches("[0-9]{"+width+"}"))throw new IllegalArgumentException("LAB_FIELD");
            fields.put(field,value);cursor+=width;
        }
        if(cursor!=text.length())throw new IllegalArgumentException("LAB_TRAILING_DATA");
        return new Message(text.substring(0,4),Map.copyOf(fields));
    }

    public static void validateResponse(Message request,Message response) {
        if(!"0210".equals(response.mti()) || !response.fields().containsKey(39))
            throw new IllegalArgumentException("LAB_RESPONSE_TYPE");
        // STAN một mình không đủ: đối chiếu cả RRN, số tiền, thời gian và mã tiền tệ.
        for(int field:new int[]{3,4,7,11,37,49})
            if(!Objects.equals(request.fields().get(field),response.fields().get(field)))
                throw new IllegalArgumentException("LAB_RESPONSE_MISMATCH");
    }

    public static Map<String,Object> trace(Message message) {
        // Tập trường lab không có PAN, PIN, track data hay khóa bí mật.
        Map<String,String> fields=new TreeMap<>();
        message.fields().forEach((id,value)->fields.put(id.toString(),value));
        return Map.of("protocol","ISO8583_TCP_LAB","mti",message.mti(),"fields",fields);
    }
}
