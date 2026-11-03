package vn.acq.simulator.iso8583;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;

// Dialect ASCII lab/demo: DE55 là binary TLV; không chứng minh binding NAPAS ngoài hệ thống.
public final class NapasCodec {
    private final Map<Integer, FieldDefinitions.Field> definitions;
    public NapasCodec() { this(FieldDefinitions.ALL); }
    NapasCodec(Map<Integer, FieldDefinitions.Field> definitions) { this.definitions = Map.copyOf(definitions); }
    public byte[] encodeBody(IsoMessage message){
        if(message.mti()==null||!message.mti().matches("[0-9]{4}"))throw new CodecException("MTI",0,0);
        boolean secondary=message.secondaryBitmap()||message.fields().keySet().stream().anyMatch(n->n>64);
        byte[] bitmap=new byte[secondary?16:8];
        if(secondary)bitmap[0]=(byte)128;
        for(int n:message.fields().keySet()){
            definition(n,4);bitmap[(n-1)/8]|=(byte)(128>>((n-1)%8));
        }
        var out=new ByteArrayOutputStream();
        out.writeBytes(message.mti().getBytes(StandardCharsets.US_ASCII));
        out.writeBytes(HexFormat.of().withUpperCase().formatHex(bitmap).getBytes(StandardCharsets.US_ASCII));
        for(var entry:message.fields().entrySet()){
            var f=definition(entry.getKey(),out.size());int offset=out.size();
            byte[] value;
            if(f.kind()==FieldDefinitions.Kind.BINARY&&entry.getValue() instanceof IsoMessage.Binary b)value=b.value();
            else if(f.kind()!=FieldDefinitions.Kind.BINARY&&entry.getValue() instanceof IsoMessage.Text t){
                for(int i=0;i<t.value().length();i++)if(t.value().charAt(i)>127)throw new CodecException("CHARSET",f.number(),offset+f.prefix()+i);
                value=t.value().getBytes(StandardCharsets.US_ASCII);
            }else throw new CodecException("TYPE",f.number(),offset);
            check(f,value,offset+f.prefix());
            if(f.prefix()>0)out.writeBytes(String.format(Locale.ROOT,"%0"+f.prefix()+"d",value.length).getBytes(StandardCharsets.US_ASCII));
            out.writeBytes(value);
        }
        if(out.size()>9999)throw new CodecException("FRAME_LENGTH",0,0);
        return out.toByteArray();
    }
    public IsoMessage decodeBody(byte[] body){
        if(body.length>9999)throw new CodecException("FRAME_LENGTH",0,0);
        require(body,0,20,0);
        for(int i=0;i<4;i++)if(body[i]<'0'||body[i]>'9')throw new CodecException("MTI",0,i);
        byte[] primary=bitmap(body,4);boolean secondary=(primary[0]&128)!=0;
        byte[] bits=primary;int p=20;
        if(secondary){bits=new byte[16];System.arraycopy(primary,0,bits,0,8);System.arraycopy(bitmap(body,20),0,bits,8,8);p=36;}
        Map<Integer,IsoMessage.Value> values=new TreeMap<>();
        for(int n=2;n<=bits.length*8;n++){
            if((bits[(n-1)/8]&(128>>((n-1)%8)))==0)continue;
            var f=definition(n,p);int length=f.maxLength();
            if(f.prefix()>0){
                require(body,p,f.prefix(),n);length=0;
                for(int i=0;i<f.prefix();i++){int c=body[p++]&255;if(c<'0'||c>'9')throw new CodecException("PREFIX",n,p-1);length=length*10+c-'0';}
            }
            if(length>f.maxLength())throw new CodecException("FIELD_LENGTH",n,p);
            require(body,p,length,n);byte[] value=Arrays.copyOfRange(body,p,p+length);check(f,value,p);
            values.put(n,f.kind()==FieldDefinitions.Kind.BINARY?new IsoMessage.Binary(value):new IsoMessage.Text(new String(value,StandardCharsets.US_ASCII)));
            p+=length;
        }
        if(p!=body.length)throw new CodecException("TRAILING_DATA",0,p);
        return new IsoMessage(new String(body,0,4,StandardCharsets.US_ASCII),values,secondary);
    }
    public byte[] encodeFrame(IsoMessage message){return IsoFraming.encode(encodeBody(message));}
    public IsoMessage decodeFrame(byte[] frame){return decodeBody(IsoFraming.decode(frame));}
    private FieldDefinitions.Field definition(int n,int offset){
        var f=definitions.get(n);if(f==null)throw new CodecException("UNSUPPORTED_FIELD",n,offset);return f;
    }
    private static byte[] bitmap(byte[] data,int offset){
        require(data,offset,16,1);byte[] bits=new byte[8];
        for(int i=0;i<16;i++){
            int c=data[offset+i]&255;int hex=c>='0'&&c<='9'?c-'0':c>='A'&&c<='F'?c-'A'+10:c>='a'&&c<='f'?c-'a'+10:-1;
            if(hex<0)throw new CodecException("BITMAP",1,offset+i);
            bits[i/2]|=(byte)(hex<<(i%2==0?4:0));
        }return bits;
    }
    private static void require(byte[] data,int p,int count,int field){if(count>data.length-p)throw new CodecException("TRUNCATED",field,p);}
    private static void check(FieldDefinitions.Field f,byte[] value,int offset){
        if(value.length>f.maxLength()||(f.prefix()==0&&value.length!=f.maxLength()))throw new CodecException("FIELD_LENGTH",f.number(),offset);
        if(f.kind()==FieldDefinitions.Kind.BINARY){BerTlv.validate(value,offset);return;}
        for(int i=0;i<value.length;i++){
            int c=value[i]&255;boolean digit=c>='0'&&c<='9',alpha=c>='A'&&c<='Z'||c>='a'&&c<='z';
            boolean valid=switch(f.kind()){
                case N -> digit;
                case AN -> digit||alpha||c==' ';
                case ANS -> c>=32&&c<=126;
                case TRACK -> digit||c=='='||c=='D';
                default -> false;
            };
            if(!valid)throw new CodecException("FIELD_CHARSET",f.number(),offset+i);
        }
    }
}
