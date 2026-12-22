package vn.acq.simulator.integration.iso8583.codec;

// Chỉ xác minh cấu trúc BER definite-length; không xác minh cryptogram hoặc ý nghĩa tag EMV.
public final class BerTlv {
    public static void validate(byte[] data,int offset){parse(data,0,data.length,offset,0);}
    private static void parse(byte[] b,int start,int end,int base,int depth){
        if(depth>16)throw new CodecException("TLV_DEPTH",55,base+start);
        int p=start;
        while(p<end){
            int tag=b[p++]&255;
            if(tag==0||tag==255)throw new CodecException("TLV_TAG",55,base+p-1);
            if((tag&31)==31){
                int count=0,v;
                do {
                    if(p>=end||++count>3)throw new CodecException("TLV_TAG",55,base+p);
                    v=b[p++]&255;
                    if(count==1&&(v&127)==0)throw new CodecException("TLV_TAG",55,base+p-1);
                }while((v&128)!=0);
            }
            if(p>=end)throw new CodecException("TLV_LENGTH",55,base+p);
            int length=b[p++]&255;
            if((length&128)!=0){
                int count=length&127;length=0;
                if(count==0||count>2||p+count>end||b[p]==0)throw new CodecException("TLV_LENGTH",55,base+p);
                for(int i=0;i<count;i++)length=(length<<8)|(b[p++]&255);
                if(length<128)throw new CodecException("TLV_LENGTH",55,base+p);
            }
            if(length>end-p)throw new CodecException("TLV_TRUNCATED",55,base+p);
            if((tag&32)!=0)parse(b,p,p+length,base,depth+1);
            p+=length;
        }
    }
    private BerTlv(){}
}
