package vn.acq.simulator.security;

import java.util.*;
import vn.acq.simulator.iso8583.*;

/** Cổng bảo mật chỉ dùng provider được inject; không tự chọn thuật toán hoặc sinh khóa/PIN/MAC. */
public interface SecurityProvider {
    record References(String providerRef,String credentialRef,String pinKeyRef,String macKeyRef,
            boolean pinRequired,boolean macRequired) {
        @Override public String toString(){return "References[REDACTED]";}
    }
    record Capability(boolean pinReady,boolean macReady) {
        public boolean ready(References refs){return (!refs.pinRequired()||pinReady)&&(!refs.macRequired()||macReady);}
    }
    record ProtectedMessage(IsoMessage message,boolean demonstrationOnly) {
        public ProtectedMessage { Objects.requireNonNull(message); }
        @Override public String toString(){return "ProtectedMessage[REDACTED]";}
    }
    @FunctionalInterface interface MacInput { byte[] authenticatedBytes(IsoMessage message); }

    Capability capability(References refs);
    ProtectedMessage protect(IsoMessage message,References refs);

    static SecurityProvider unavailable(){return demonstration(null,null);}

    // Chỉ cho lab: quy tắc byte MAC phải được cấp riêng, không dùng encode toàn bản tin có MAC làm mặc định.
    static SecurityProvider demonstration(MessageSecurityProvider provider,MacInput macInput){
        return new SecurityProvider(){
            public Capability capability(References refs){
                Objects.requireNonNull(refs);
                try {
                    boolean matches=provider!=null&&nonblank(refs.providerRef())&&refs.providerRef().equals(provider.providerReference());
                    return new Capability(matches&&nonblank(refs.pinKeyRef())&&provider.supportsPinKeyReference(refs.pinKeyRef()),
                        matches&&macInput!=null&&nonblank(refs.macKeyRef())&&provider.supportsMacKeyReference(refs.macKeyRef()));
                }catch(RuntimeException failed){throw blocked("SECURITY_PROVIDER_FAILED");}
            }
            public ProtectedMessage protect(IsoMessage message,References refs){
                Objects.requireNonNull(message);Objects.requireNonNull(refs);
                var support=capability(refs);
                if(refs.pinRequired()&&(!support.pinReady()||!nonblank(refs.credentialRef())))throw blocked("PIN_PROVIDER_UNAVAILABLE");
                if(refs.macRequired()&&!support.macReady())throw blocked("MAC_PROVIDER_UNAVAILABLE");
                // DE52/128 chỉ được thêm bởi provider; không chấp nhận dữ liệu bảo mật tự khai báo từ caller.
                if(message.fields().containsKey(52)||message.fields().containsKey(64)||message.fields().containsKey(128))
                    throw blocked("UNTRUSTED_SECURITY_FIELD");
                var fields=new TreeMap<>(message.fields());
                byte[] bytes=null;
                try {
                    if(refs.pinRequired())fields.put(52,required(provider.encryptedPin(refs.credentialRef(),refs.pinKeyRef())));
                    var prepared=new IsoMessage(message.mti(),fields,message.secondaryBitmap());
                    if(refs.macRequired()){
                        bytes=Objects.requireNonNull(macInput.authenticatedBytes(prepared)).clone();
                        if(bytes.length==0)throw blocked("MAC_INPUT_REQUIRED");
                        fields.put(128,required(provider.generateMac(bytes,refs.macKeyRef())));
                    }
                    return new ProtectedMessage(new IsoMessage(message.mti(),fields,message.secondaryBitmap()),true);
                }catch(RuntimeException failed){
                    // Không giữ cause/message có thể chứa PIN/key/provider payload.
                    throw blocked("SECURITY_PROTECTION_FAILED");
                }finally{if(bytes!=null)Arrays.fill(bytes,(byte)0);}
            }
        };
    }
    private static boolean nonblank(String value){return value!=null&&!value.isBlank();}
    private static IsoMessage.Text required(IsoMessage.Text value){
        // AN16 là envelope nguồn; thuật toán/kiểm chứng mật mã thuộc provider đã được cấp.
        if(value==null||!value.value().matches("[A-Za-z0-9]{16}"))
            throw blocked("INVALID_PROVIDER_OUTPUT");
        return value;
    }
    private static IllegalStateException blocked(String code){return new IllegalStateException(code);}
}
