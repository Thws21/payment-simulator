package vn.acq.simulator;

import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import vn.acq.simulator.contract.*;
import vn.acq.simulator.iso8583.*;
import vn.acq.simulator.security.SecurityProvider;
import vn.acq.simulator.transport.*;
import static org.assertj.core.api.Assertions.*;

class NetworkSessionTest {
    // S2 §7.7.1/2: các byte ASCII/bitmap tự viết dưới đây chỉ là oracle demo, không phải vector peer được cấp.
    static final SecurityProvider.References NONE=new SecurityProvider.References(null,null,null,null,false,false);
    static final SecurityProvider.References BOTH=new SecurityProvider.References("synthetic-provider","synthetic-credential","synthetic-pin-ref","synthetic-mac-ref",true,true);
    static final IsoMessage FINANCIAL=IsoMessage.text("0200",Map.of(2,"9999990000000001"),false);
    static IsoMessage request(String code){return IsoMessage.text("0800",Map.of(7,"1103010203",11,"123456",32,"999999",70,code),true);}
    static byte[] response(String stan,String rc,String code){
        return ascii("0810822000010200000004000000000000001103010203"+stan+"06999999"+rc+code);
    }
    static byte[] keyResponse(String security){
        return ascii("0810"+(security==null?"8220000102010000":"8220000102010800")+"0400000000000000"+
            "110301020312345606999999D0"+"018SYNTHETIC-EXCHANGE"+(security==null?"":security)+"161");
    }
    static byte[] ascii(String value){return value.getBytes(StandardCharsets.US_ASCII);}
    static void await(BooleanSupplier condition)throws Exception{
        long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);
        while(!condition.getAsBoolean()&&System.nanoTime()<until)Thread.sleep(5);
        assertThat(condition.getAsBoolean()).as("bounded local session transition").isTrue();
    }
    static class Lab implements AutoCloseable {
        final ServerSocket server=new ServerSocket(0);
        final BlockingQueue<byte[]> financial=new LinkedBlockingQueue<>();
        final CountDownLatch lost=new CountDownLatch(1);
        final NetworkSession session;
        Socket peer;
        Lab(boolean key,SecurityProvider security,SecurityProvider.References refs,int timeout)throws Exception{
            server.setSoTimeout(3000);
            session=NetworkSession.demonstration(Map.of("host","127.0.0.1","port",server.getLocalPort(),"responseTimeoutMs",timeout,
                "reconnectInitialMs",20,"reconnectMaxMs",20,"reconnectJitter",0),
                (body,at)->financial.add(body),lost::countDown,new NetworkSession.DemonstrationPolicy(Set.of("D0"),true,key,refs),security);
            session.start();peer=server.accept();peer.setSoTimeout(3000);
            await(()->session.demonstrationReadiness().established());
        }
        Lab()throws Exception{this(false,SecurityProvider.unavailable(),NONE,1500);}
        byte[] send(IsoMessage request)throws Exception{
            assertThat(session.sendManagement(request).state()).isEqualTo(TcpConnectionManager.WriteState.WRITTEN);
            return IsoFraming.readBody(peer.getInputStream());
        }
        void reply(byte[] body)throws Exception{peer.getOutputStream().write(IsoFraming.encode(body));peer.getOutputStream().flush();}
        void signon()throws Exception{send(request("001"));reply(response("123456","D0","001"));await(()->session.demonstrationReadiness().signedOn());}
        public void close()throws Exception{session.close();peer.close();server.close();}
    }
    @Test void establishedWithoutSignonNotReady()throws Exception{
        try(var lab=new Lab()){
            assertThat(lab.session.demonstrationReadiness().established()).isTrue();
            assertThat(lab.session.demonstrationReadiness().ready()).isFalse();
            assertThat(lab.session.demonstrationReadiness().blockers()).contains("SIGNON_REQUIRED");
        }
    }
    @Test void signonUsesSourceValuesAndOnlyMatchingResponsePromotesDemoSession()throws Exception{
        try(var lab=new Lab()){
            assertThat(lab.send(request("001"))).isEqualTo(ascii("080082200001000000000400000000000000110301020312345606999999001"));
            lab.reply(response("654321","D0","001"));await(()->lab.session.lastManagementCode().equals("NETWORK_RESPONSE_MISMATCH"));
            assertThat(lab.session.demonstrationReadiness().ready()).isFalse();
            lab.reply(response("123456","D0","001"));await(()->lab.session.demonstrationReadiness().ready());
            assertThat(lab.financial).isEmpty();
        }
    }
    @ParameterizedTest @ValueSource(strings={"1104010203","1103010204"})
    void wrongTransmissionDateDoesNotConsumeOutstandingRequest(String wrong)throws Exception{
        try(var lab=new Lab()){
            lab.send(request("001"));lab.reply(ascii(new String(response("123456","D0","001"),StandardCharsets.US_ASCII).replace("1103010203",wrong)));
            await(()->lab.session.lastManagementCode().equals("NETWORK_RESPONSE_MISMATCH"));
            assertThat(lab.session.demonstrationReadiness().ready()).isFalse();
            lab.reply(response("123456","D0","001"));await(()->lab.session.demonstrationReadiness().ready());
        }
    }
    @Test void networkResponseCodeDoesNotInheritFinancialApproval()throws Exception{
        try(var lab=new Lab()){
            lab.send(request("001"));lab.reply(response("123456","00","001"));
            await(()->lab.session.lastManagementCode().equals("DEMONSTRATION_NETWORK_REJECTED"));
            assertThat(lab.session.demonstrationReadiness().ready()).isFalse();
        }
    }
    @Test void signoffDropsReadinessAndUnsolicitedOldSignonCannotRestoreIt()throws Exception{
        try(var lab=new Lab()){
            lab.signon();lab.send(request("002"));assertThat(lab.session.demonstrationReadiness().ready()).isFalse();
            lab.reply(response("123456","D0","002"));await(()->lab.session.lastManagementCode().equals("DEMONSTRATION_NETWORK_ACCEPTED"));
            lab.reply(response("123456","D0","001"));Thread.sleep(50);
            assertThat(lab.session.demonstrationReadiness().ready()).isFalse();
        }
    }
    @Test void echoTimeoutDisconnectsAndReconnectDoesNotReplayOrCarrySignon()throws Exception{
        try(var lab=new Lab(false,SecurityProvider.unavailable(),NONE,120)){
            lab.signon();lab.send(request("301"));
            assertThat(lab.lost.await(3,TimeUnit.SECONDS)).isTrue();
            lab.peer.close();lab.peer=lab.server.accept();lab.peer.setSoTimeout(100);
            await(()->lab.session.demonstrationReadiness().established());
            assertThat(lab.session.demonstrationReadiness().signedOn()).isFalse();
            assertThatThrownBy(()->lab.peer.getInputStream().read()).isInstanceOf(SocketTimeoutException.class);
            lab.reply(response("123456","D0","301"));Thread.sleep(30);
            assertThat(lab.session.demonstrationReadiness().ready()).isFalse();
        }
    }
    @Test void rejectedEchoDisconnectsButAcceptedEchoDoesNotSignon()throws Exception{
        try(var lab=new Lab()){
            lab.send(request("301"));lab.reply(response("123456","D0","301"));
            await(()->lab.session.lastManagementCode().equals("DEMONSTRATION_NETWORK_ACCEPTED"));
            assertThat(lab.session.demonstrationReadiness().signedOn()).isFalse();
            lab.signon();var fields=new TreeMap<>(request("301").fields());fields.put(11,new IsoMessage.Text("123457"));
            lab.send(new IsoMessage("0800",fields,true));lab.reply(response("123457","D1","301"));
            assertThat(lab.lost.await(3,TimeUnit.SECONDS)).isTrue();
            assertThat(lab.session.demonstrationReadiness().ready()).isFalse();
        }
    }
    @Test void onlyOneManagementIntentMayBeOutstanding()throws Exception{
        try(var lab=new Lab()){
            lab.send(request("001"));
            assertThat(lab.session.sendManagement(request("301")).state()).isEqualTo(TcpConnectionManager.WriteState.NOT_SENT);
            lab.peer.setSoTimeout(80);
            assertThatThrownBy(()->lab.peer.getInputStream().read()).isInstanceOf(SocketTimeoutException.class);
            lab.reply(response("123456","D0","001"));await(()->lab.session.demonstrationReadiness().ready());
        }
    }
    @Test void keyExchangeRequiresDe48EchoAndOptionalDe53EchoButDoesNotInstallKeys()throws Exception{
        var refs=new SecurityProvider.References("synthetic-provider",null,null,"synthetic-mac-ref",false,true);
        try(var lab=new Lab(true,synthetic(),refs,1500)){
            lab.signon();assertThat(lab.session.demonstrationReadiness().ready()).isFalse();
            var fields=new TreeMap<>(request("161").fields());fields.put(48,new IsoMessage.Text("SYNTHETIC-EXCHANGE"));fields.put(53,new IsoMessage.Text("1234567890123456"));
            assertThat(lab.send(new IsoMessage("0800",fields,true))).isEqualTo(ascii("080082200001000108000400000000000000110301020312345606999999018SYNTHETIC-EXCHANGE1234567890123456161"));
            lab.reply(keyResponse("1234567890123457"));await(()->lab.session.lastManagementCode().equals("NETWORK_RESPONSE_MISMATCH"));
            lab.reply(ascii(new String(keyResponse(null),StandardCharsets.US_ASCII).replace("SYNTHETIC-EXCHANGE","SYNTHETIC-EXCHANGX")));
            Thread.sleep(30);assertThat(lab.session.demonstrationReadiness().keyExchangeMatched()).isFalse();
            // OE cho phép bỏ DE53; DE48 vẫn phải echo chính xác.
            lab.reply(keyResponse(null));await(()->lab.session.demonstrationReadiness().ready());
        }
    }
    @Test void keyExchangeMatchCannotReplaceMissingMacProviderEvidence()throws Exception{
        try(var lab=new Lab(true,SecurityProvider.unavailable(),BOTH,1500)){
            lab.signon();var fields=new TreeMap<>(request("161").fields());fields.put(48,new IsoMessage.Text("SYNTHETIC-EXCHANGE"));
            lab.send(new IsoMessage("0800",fields,true));lab.reply(keyResponse(null));
            await(()->lab.session.demonstrationReadiness().keyExchangeMatched());
            assertThat(lab.session.demonstrationReadiness().providerReady()).isFalse();
            assertThat(lab.session.demonstrationReadiness().ready()).isFalse();
        }
    }
    @Test void completeMetadataAndDemoSignonNeverDeclareExternalReady()throws Exception{
        try(var lab=new Lab()){
            lab.signon();var f=new BindingProfile.Framing("ASCII_DECIMAL",4,false,false,"","US-ASCII","ASCII_HEX",9999);
            var l=new BindingProfile.Leg("synthetic-peer",BindingProfile.TcpRole.CLIENT,new BindingProfile.Endpoint("10.17.0.10",18001),
                new BindingProfile.Endpoint("10.17.0.11",18002),f,new BindingProfile.Timeouts(1000,1000,1000),
                new BindingProfile.Security("synthetic-transport","synthetic-provider","synthetic-approval"),"synthetic-adapter","synthetic-dialect","synthetic-network","synthetic-correlation");
            var binding=new BindingProfile("synthetic-binding","1",true,l,l,"synthetic-codes","synthetic-vectors","synthetic-approval");
            assertThat(new ContractValidator().validateContract(binding).readiness()).isEqualTo(ContractValidator.Readiness.READY);
            assertThat(lab.session.ready(binding).ready()).isFalse();
            assertThat(lab.session.ready(binding).blockers()).contains("EXTERNAL_RUNTIME_UNVERIFIED");
        }
    }
    @Test void sourceValidationRejectsInventedFieldsAndMissingKeyDataBeforeWire()throws Exception{
        try(var lab=new Lab()){
            assertThatThrownBy(()->lab.session.sendManagement(request("161"))).isInstanceOf(CodecException.class).hasMessageContaining("PROFILE_REQUIRED DE=48");
            var fields=new TreeMap<>(request("001").fields());fields.put(48,new IsoMessage.Text("SYNTHETIC"));
            assertThatThrownBy(()->lab.session.sendManagement(new IsoMessage("0800",fields,true))).isInstanceOf(CodecException.class).hasMessageContaining("PROFILE_UNKNOWN_FIELD");
            assertThatThrownBy(()->lab.session.sendManagement(request("999"))).hasMessage("UNSUPPORTED_NETWORK_CODE");
            lab.peer.setSoTimeout(80);assertThatThrownBy(()->lab.peer.getInputStream().read()).isInstanceOf(SocketTimeoutException.class);
        }
    }
    @Test void missingMacProviderBlocksRequiredMessage(){
        assertThatThrownBy(()->SecurityProvider.unavailable().protect(FINANCIAL,new SecurityProvider.References(null,null,null,"synthetic-mac-ref",false,true)))
            .hasMessage("MAC_PROVIDER_UNAVAILABLE");
        assertThatThrownBy(()->SecurityProvider.unavailable().protect(FINANCIAL,BOTH)).hasMessage("PIN_PROVIDER_UNAVAILABLE");
    }
    static class SyntheticEngine implements MessageSecurityProvider {
        public String providerReference(){return "synthetic-provider";}
        public boolean supportsPinKeyReference(String ref){return "synthetic-pin-ref".equals(ref);}
        public boolean supportsMacKeyReference(String ref){return "synthetic-mac-ref".equals(ref);}
        public IsoMessage.Text encryptedPin(String credential){
            if(!"synthetic-credential".equals(credential))throw new IllegalStateException("PRIVATE PROVIDER ERROR");
            return new IsoMessage.Text("1234567890ABCDEF");
        }
        public IsoMessage.Text generateMac(byte[] bytes){
            assertThat(bytes).isEqualTo(ascii("SYNTHETIC-AUTHENTICATED-BYTES"));
            return new IsoMessage.Text("FEDCBA0987654321");
        }
        public IsoMessage.Text encryptedPin(String credential,String keyRef){
            assertThat(keyRef).isEqualTo("synthetic-pin-ref");return encryptedPin(credential);
        }
        public IsoMessage.Text generateMac(byte[] bytes,String keyRef){
            assertThat(keyRef).isEqualTo("synthetic-mac-ref");return generateMac(bytes);
        }
        public boolean verifyMac(byte[] bytes,IsoMessage.Text mac){throw new UnsupportedOperationException();}
    }
    static SecurityProvider synthetic(){return SecurityProvider.demonstration(new SyntheticEngine(),message->ascii("SYNTHETIC-AUTHENTICATED-BYTES"));}
    @Test void protectUsesActualCompatibleProviderAndNeverChangesOriginalOrPrintsSecrets(){
        var protectedMessage=synthetic().protect(FINANCIAL,BOTH);
        assertThat(FINANCIAL.fields()).doesNotContainKeys(52,128);
        assertThat(protectedMessage.message().text(52)).isEqualTo("1234567890ABCDEF");
        assertThat(protectedMessage.message().text(128)).isEqualTo("FEDCBA0987654321");
        assertThat(protectedMessage.demonstrationOnly()).isTrue();
        assertThat(protectedMessage.toString()+protectedMessage.message()+BOTH).doesNotContain("9999990000000001","1234567890ABCDEF","synthetic-credential","synthetic-pin-ref");
        assertThatThrownBy(()->protectedMessage.message().fields().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(()->synthetic().protect(protectedMessage.message(),BOTH)).hasMessage("UNTRUSTED_SECURITY_FIELD");
    }
    @Test void providerReferenceOrKeyMismatchBlocksAndProviderErrorIsSanitized(){
        assertThatThrownBy(()->synthetic().protect(FINANCIAL,new SecurityProvider.References("different-provider","synthetic-credential","synthetic-pin-ref","synthetic-mac-ref",true,true))).hasMessage("PIN_PROVIDER_UNAVAILABLE");
        assertThatThrownBy(()->synthetic().protect(FINANCIAL,new SecurityProvider.References("synthetic-provider","synthetic-credential","other-pin-ref","synthetic-mac-ref",true,true))).hasMessage("PIN_PROVIDER_UNAVAILABLE");
        assertThatThrownBy(()->synthetic().protect(FINANCIAL,new SecurityProvider.References("synthetic-provider","bad-credential","synthetic-pin-ref","synthetic-mac-ref",true,true)))
            .hasMessage("SECURITY_PROTECTION_FAILED").hasNoCause();
    }
    @Test void legacyProviderWithoutCapabilityEvidenceCannotSupplyZeroStandins(){
        MessageSecurityProvider unsupported=new MessageSecurityProvider(){
            public IsoMessage.Text encryptedPin(String ref){throw new AssertionError("must not call unsupported provider");}
            public IsoMessage.Text generateMac(byte[] bytes){return new IsoMessage.Text("0000000000000000");}
            public boolean verifyMac(byte[] bytes,IsoMessage.Text mac){return true;}
        };
        assertThat(SecurityProvider.demonstration(unsupported,message->ascii("SYNTHETIC")).capability(BOTH).ready(BOTH)).isFalse();
        assertThatThrownBy(()->SecurityProvider.demonstration(unsupported,message->ascii("SYNTHETIC")).protect(FINANCIAL,BOTH)).hasMessage("PIN_PROVIDER_UNAVAILABLE");
    }
    @Test void protectionPassesSelectedKeyReferencesToProviderInsteadOfUsingAnImplicitKey(){
        var provider=new SyntheticEngine(){
            public IsoMessage.Text encryptedPin(String credential){throw new IllegalStateException("implicit key forbidden");}
            public IsoMessage.Text generateMac(byte[] bytes){throw new IllegalStateException("implicit key forbidden");}
            public IsoMessage.Text encryptedPin(String credential,String keyRef){
                assertThat(keyRef).isEqualTo("synthetic-pin-ref");return super.encryptedPin(credential);
            }
            public IsoMessage.Text generateMac(byte[] bytes,String keyRef){
                assertThat(keyRef).isEqualTo("synthetic-mac-ref");return super.generateMac(bytes);
            }
        };
        var facade=SecurityProvider.demonstration(provider,message->ascii("SYNTHETIC-AUTHENTICATED-BYTES"));
        assertThatCode(()->facade.protect(FINANCIAL,BOTH)).doesNotThrowAnyException();
    }
    @Test void reusedCorrelationCannotLetADelayedOldSignonSatisfyANewIntent()throws Exception{
        try(var lab=new Lab()){
            lab.signon();lab.send(request("002"));lab.reply(response("123456","D0","002"));
            await(()->lab.session.lastManagementCode().equals("DEMONSTRATION_NETWORK_ACCEPTED"));
            assertThat(lab.session.sendManagement(request("001")).state()).isEqualTo(TcpConnectionManager.WriteState.NOT_SENT);
            lab.reply(response("123456","D0","001"));Thread.sleep(30);
            assertThat(lab.session.demonstrationReadiness().ready()).isFalse();
        }
    }
    @Test void providerOutputUsesSourceAn16ShapeWithoutInventingACryptoAlgorithm(){
        var provider=new SyntheticEngine(){
            public IsoMessage.Text generateMac(byte[] bytes,String keyRef){return new IsoMessage.Text("SYNTHETICMAC1234");}
        };
        var facade=SecurityProvider.demonstration(provider,message->ascii("SYNTHETIC-AUTHENTICATED-BYTES"));
        assertThatCode(()->facade.protect(FINANCIAL,BOTH)).doesNotThrowAnyException();
    }
    @Test void validNetworkRejectionRetainsItsOwnResponseCode()throws Exception{
        try(var lab=new Lab()){
            lab.send(request("001"));lab.reply(response("123456","D1","001"));
            await(()->lab.session.lastManagementCode().equals("DEMONSTRATION_NETWORK_REJECTED"));
            assertThat(lab.session.lastNetworkResponseCode()).isEqualTo("D1");
        }
    }
    private static ScheduledThreadPoolExecutor deadlineScheduler(NetworkSession session)throws Exception{
        var field=NetworkSession.class.getDeclaredField("timer");field.setAccessible(true);
        assertThat(field.get(session)).as("deadline queue must be observable for the bounded-retention regression")
            .isInstanceOf(ScheduledThreadPoolExecutor.class);
        return (ScheduledThreadPoolExecutor)field.get(session);
    }
    @ParameterizedTest @ValueSource(strings={"D0","D1"})
    void cancelledManagementDeadlinesDoNotAccumulateAcrossResponsesReconnectAndClose(String rc)throws Exception{
        try(var lab=new Lab(false,SecurityProvider.unavailable(),NONE,Integer.MAX_VALUE)){
            var scheduler=deadlineScheduler(lab.session);
            for(int generation=0;generation<3;generation++){
                for(int index=0;index<4;index++){
                    String stan=String.format(Locale.ROOT,"%06d",generation*10+index);
                    var fields=new TreeMap<>(request("001").fields());fields.put(11,new IsoMessage.Text(stan));
                    lab.send(new IsoMessage("0800",fields,true));
                    assertThat(scheduler.getQueue()).as("one live management deadline").hasSize(1);
                    assertThat(lab.session.sendManagement(request("301")).state()).isEqualTo(TcpConnectionManager.WriteState.NOT_SENT);
                    assertThat(scheduler.getQueue()).as("rejected admission adds no deadline").hasSize(1);
                    lab.reply(response(stan,rc,"001"));
                    await(()->lab.session.lastManagementCode().equals(rc.equals("D0")?"DEMONSTRATION_NETWORK_ACCEPTED":"DEMONSTRATION_NETWORK_REJECTED"));
                    assertThat(scheduler.getQueue()).as("completed response removes its cancelled long deadline").isEmpty();
                }
                lab.send(request("301"));
                assertThat(scheduler.getQueue()).hasSize(1);
                lab.peer.close();
                await(()->scheduler.getQueue().isEmpty());
                lab.peer=lab.server.accept();lab.peer.setSoTimeout(3000);
                await(()->lab.session.demonstrationReadiness().established());
                assertThat(scheduler.getQueue()).as("new generation keeps no old deadlines").isEmpty();
            }
            lab.send(request("001"));assertThat(scheduler.getQueue()).hasSize(1);
            lab.session.close();
            assertThat(scheduler.getQueue()).as("close removes the last pending deadline").isEmpty();
            assertThat(scheduler.isShutdown()).isTrue();
            assertThat(scheduler.awaitTermination(3,TimeUnit.SECONDS)).isTrue();
        }
    }
}
