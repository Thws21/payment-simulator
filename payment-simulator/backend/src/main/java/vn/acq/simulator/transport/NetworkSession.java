package vn.acq.simulator.transport;

import java.net.InetAddress;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BiConsumer;
import vn.acq.simulator.contract.*;
import vn.acq.simulator.iso8583.*;
import vn.acq.simulator.security.SecurityProvider;

/** Phiên gắn với thế hệ socket thật; READY ngoài hệ thống luôn cần cổng xác minh độc lập. */
public final class NetworkSession implements AutoCloseable {
    public record Readiness(boolean ready,boolean established,boolean signedOn,boolean keyExchangeMatched,
            boolean providerReady,List<String> blockers) {
        public Readiness { blockers=List.copyOf(blockers); }
    }
    public record DemonstrationPolicy(Set<String> acceptedNetworkCodes,boolean signonRequired,
            boolean keyExchangeRequired,SecurityProvider.References references) {
        public DemonstrationPolicy {
            acceptedNetworkCodes=Set.copyOf(acceptedNetworkCodes);Objects.requireNonNull(references);
            if(acceptedNetworkCodes.isEmpty()||acceptedNetworkCodes.stream().anyMatch(c->!c.matches("[A-Za-z0-9]{2}")))
                throw new IllegalArgumentException("INVALID_DEMONSTRATION_NETWORK_CODES");
        }
        @Override public String toString(){return "DemonstrationPolicy[REDACTED]";}
    }
    private record Pending(long generation,IsoMessage request,String profile,long deadline) {
        @Override public String toString(){return "Pending[REDACTED]";}
    }
    private record Correlation(String date,String stan,String institution,String operation) {
        @Override public String toString(){return "Correlation[REDACTED]";}
    }
    private final TcpConnectionManager transport;
    private final IsoCodec codec=new IsoCodec();
    private final ScheduledThreadPoolExecutor timer=new ScheduledThreadPoolExecutor(1);
    private final DemonstrationPolicy policy;
    private final SecurityProvider security;
    private final int responseMillis;
    private final BiConsumer<byte[],Instant> receive;
    private final Runnable disconnected;
    private long generation;
    private boolean established,signedOn,keyExchangeMatched,closed;
    private Pending pending;
    // Không cho tuple đã dùng nhận nhầm response cũ; chặn admission khi hết dung lượng thay vì quên lịch sử.
    private final Set<Correlation> used=new HashSet<>();
    private ScheduledFuture<?> expiry;
    private String lastCode="SESSION_NOT_STARTED";
    private String lastNetworkResponseCode;

    public static NetworkSession laboratory(Map<String,Object> settings,BiConsumer<byte[],Instant> receive,Runnable disconnected){
        return new NetworkSession(settings,receive,disconnected,null,SecurityProvider.unavailable());
    }
    public static NetworkSession demonstration(Map<String,Object> settings,BiConsumer<byte[],Instant> receive,Runnable disconnected,
            DemonstrationPolicy policy,SecurityProvider security){
        return new NetworkSession(settings,receive,disconnected,Objects.requireNonNull(policy),Objects.requireNonNull(security));
    }
    private NetworkSession(Map<String,Object> settings,BiConsumer<byte[],Instant> receive,Runnable disconnected,
            DemonstrationPolicy policy,SecurityProvider security){
        this.policy=policy;this.security=security;this.receive=Objects.requireNonNull(receive);this.disconnected=Objects.requireNonNull(disconnected);
        Object timeout=settings.getOrDefault("responseTimeoutMs",3000);
        if(!(timeout instanceof Number n)||n.doubleValue()!=n.longValue()||n.longValue()<1||n.longValue()>Integer.MAX_VALUE)
            throw new IllegalArgumentException("INVALID_NETWORK_RESPONSE_TIMEOUT");
        responseMillis=((Number)timeout).intValue();
        // Hủy deadline phải bỏ ngay phần tử trong queue, kể cả khi socket đã sang thế hệ mới.
        timer.setRemoveOnCancelPolicy(true);
        transport=new TcpConnectionManager(settings,(body,at)->{},()->{},InetAddress::getByName,new TcpConnectionManager.ConnectionEvents(){
            public void established(long current){connected(current);}
            public void received(long current,byte[] body,Instant at){onBody(current,body,at);}
            public void disconnected(long current){lost(current);}
        });
    }
    public void start(){transport.start();}
    private synchronized void connected(long current){
        generation=current;established=true;signedOn=false;keyExchangeMatched=false;clearPending();used.clear();lastCode="SIGNON_REQUIRED";
    }
    private void lost(long current){
        boolean notify;
        synchronized(this){
            if(current!=generation||!established)return;
            established=false;signedOn=false;keyExchangeMatched=false;clearPending();notify=!closed;
            if(!lastCode.equals("NETWORK_RESPONSE_TIMEOUT")&&!lastCode.equals("DEMONSTRATION_NETWORK_REJECTED"))lastCode="TCP_DISCONNECTED";
        }
        if(notify)disconnected.run();
    }
    // Metadata đầy đủ không phải bằng chứng endpoint/framing/provider/RC/golden vector đã được nghiệm thu.
    public synchronized Readiness ready(BindingProfile binding){
        var blockers=new ArrayList<String>();
        if(new ContractValidator().validateContract(binding).readiness()!=ContractValidator.Readiness.READY)blockers.add("INTEGRATION_CONTRACT_BLOCKED");
        blockers.add("EXTERNAL_RUNTIME_UNVERIFIED");
        return readiness(blockers);
    }
    public synchronized Readiness demonstrationReadiness(){
        var blockers=new ArrayList<String>();
        if(policy==null)blockers.add("DEMONSTRATION_POLICY_REQUIRED");
        return readiness(blockers);
    }
    private Readiness readiness(List<String> blockers){
        boolean providerReady=false;
        if(policy!=null){
            try{providerReady=security.capability(policy.references()).ready(policy.references());}
            catch(RuntimeException failed){blockers.add("SECURITY_PROVIDER_FAILED");}
        }
        if(!established)blockers.add("TCP_NOT_ESTABLISHED");
        if(policy==null||policy.signonRequired()&&!signedOn)blockers.add("SIGNON_REQUIRED");
        if(policy!=null&&policy.keyExchangeRequired()&&!keyExchangeMatched)blockers.add("KEY_EXCHANGE_REQUIRED");
        if(!providerReady)blockers.add("SECURITY_PROVIDER_NOT_READY");
        return new Readiness(blockers.isEmpty(),established,signedOn,keyExchangeMatched,providerReady,blockers);
    }
    public synchronized String lastManagementCode(){return lastCode;}
    public synchronized String lastNetworkResponseCode(){return lastNetworkResponseCode;}
    public TcpConnectionManager.WriteEvidence sendManagement(IsoMessage request){
        if(policy==null)throw new IllegalStateException("DEMONSTRATION_POLICY_REQUIRED");
        String code=request.text(70);
        String profile=switch(code==null?"":code){
            case "001","002","301"->"network-management";
            case "161"->"key-exchange";
            default->throw new IllegalArgumentException("UNSUPPORTED_NETWORK_CODE");
        };
        byte[] body=codec.encodeDemonstration(request,profile,FieldCatalog.Direction.MEMBER_TO_SW,
            IsoCodec.ValidationContext.empty(),FieldCatalog.DEMONSTRATION_DIALECT);
        final Pending[] intent={null};
        var evidence=transport.send(body,current->{
            synchronized(this){
                if(closed||!established||generation!=current)throw new IllegalStateException("STALE_SESSION");
                if(pending!=null)throw new IllegalStateException("NETWORK_REQUEST_PENDING");
                var correlation=new Correlation(request.text(7),request.text(11),request.text(32),code);
                if(used.size()>=1024||!used.add(correlation))throw new IllegalStateException("NETWORK_CORRELATION_UNAVAILABLE");
                pending=new Pending(current,request,profile,System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(responseMillis));
                intent[0]=pending;
                if("002".equals(code)){signedOn=false;keyExchangeMatched=false;}
                expiry=timer.schedule(()->expire(intent[0]),responseMillis,TimeUnit.MILLISECONDS);
                lastCode="NETWORK_REQUEST_PENDING";
            }
        });
        if(evidence.state()!=TcpConnectionManager.WriteState.WRITTEN){
            synchronized(this){if(pending!=null&&pending==intent[0]){clearPending();lastCode=evidence.code();}}
        }
        return evidence;
    }
    private void expire(Pending expected){
        synchronized(this){
            if(pending!=expected)return;
            clearPending();signedOn=false;keyExchangeMatched=false;lastCode="NETWORK_RESPONSE_TIMEOUT";
        }
        transport.disconnect(expected.generation());
    }
    private void onBody(long current,byte[] body,Instant at){
        // MTI quản lý không được chuyển sang correlation tài chính, kể cả response không còn pending.
        boolean management=body.length>=4&&body[0]=='0'&&body[1]=='8';
        if(!management){receive.accept(body,at);return;}
        Pending expected;
        synchronized(this){
            if(!established||generation!=current||pending==null)return;
            expected=pending;
        }
        if(System.nanoTime()>=expected.deadline()){expire(expected);return;}
        IsoMessage response;
        try{
            response=codec.decodeDemonstration(body,expected.profile(),FieldCatalog.Direction.SW_TO_MEMBER,
                new IsoCodec.ValidationContext(Map.of(),expected.request().fields(),null),FieldCatalog.DEMONSTRATION_DIALECT);
        }catch(RuntimeException invalid){synchronized(this){if(pending==expected)lastCode="NETWORK_RESPONSE_MISMATCH";}return;}
        boolean close=false;
        synchronized(this){
            if(pending!=expected||generation!=current||!established)return;
            if(System.nanoTime()>=expected.deadline()){close=true;clearPending();signedOn=false;keyExchangeMatched=false;lastCode="NETWORK_RESPONSE_TIMEOUT";}
            else {
                clearPending();
                lastNetworkResponseCode=response.text(39);
                boolean accepted=policy.acceptedNetworkCodes().contains(response.text(39));
                lastCode=accepted?"DEMONSTRATION_NETWORK_ACCEPTED":"DEMONSTRATION_NETWORK_REJECTED";
                switch(expected.request().text(70)){
                    case "001"->{signedOn=accepted;keyExchangeMatched=false;}
                    case "002"->{signedOn=false;keyExchangeMatched=false;}
                    case "161"->keyExchangeMatched=accepted;
                    case "301"->{if(!accepted){signedOn=false;keyExchangeMatched=false;close=true;}}
                }
            }
        }
        if(close)transport.disconnect(current);
    }
    private void clearPending(){pending=null;if(expiry!=null){expiry.cancel(false);expiry=null;}}
    /** Luồng lab hiện có: ghi socket không tự chứng minh phiên bên ngoài đã sẵn sàng. */
    public TcpConnectionManager.WriteEvidence sendLaboratoryFrame(byte[] frame,Runnable starting,Runnable written){
        return transport.sendFrame(frame,starting,written);
    }
    public TcpConnectionManager.WriteEvidence sendDemonstrationFrame(byte[] frame,Runnable starting,Runnable written){
        // Kiểm tra sau khi chọn socket thật; phiên mới/reconnect không thừa hưởng sign-on của phiên cũ.
        return transport.sendFrame(frame,()->{
            synchronized(this){
                if(!demonstrationReadiness().ready())throw new IllegalStateException("DEMONSTRATION_SESSION_NOT_READY");
                starting.run();
            }
        },written);
    }
    @Override public void close(){
        synchronized(this){closed=true;clearPending();signedOn=false;keyExchangeMatched=false;}
        transport.close();timer.shutdownNow();
    }
}
