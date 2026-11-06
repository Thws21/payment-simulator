package vn.acq.simulator.transaction;

import vn.acq.simulator.transaction.port.ExecutionTransport;

import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
public class ExecutionWorker implements ExecutionTransport.Receiver {
    private final ExecutionRepository repository;
    private final TransactionTemplate tx;
    private final ExecutionJournal journal;
    private final ExecutionTransport transport;
    private final TransactionLifecycle lifecycle;
    private final RetailHandler retail;
    private final RecoveryWorker recovery;
    private final DeadlineService deadlines;
    private final boolean enabled;
    private volatile boolean ready=false;
    public ExecutionWorker(ExecutionRepository repository,TransactionTemplate tx,ExecutionJournal journal,ExecutionTransport transport,
                           @Value("${acq.worker-enabled:true}") boolean enabled,TransactionLifecycle lifecycle,RetailHandler retail,RecoveryWorker recovery,DeadlineService deadlines){
        this.repository=repository;this.tx=tx;this.journal=journal;this.transport=transport;this.enabled=enabled;
        this.lifecycle=lifecycle;
        this.retail=retail;
        this.recovery=recovery;this.deadlines=deadlines;
    }
    @EventListener(ApplicationReadyEvent.class)
    public synchronized void recover(){
        // Chỉ chạy một instance trong Slice 1. Không phát lại lần đang gửi khi tiến trình cũ chết.
        recovery.recoverPending(java.time.Instant.now());
        for(var row:repository.persistentConnections()){
            transport.connect((UUID)row.get("id"),object(row.get("settings")),this);
        }
        ready=true;
    }
    @Scheduled(fixedDelay=200)
    public synchronized void tick(){
        if(!enabled || !ready)return;
        processNext();
    }
    // Một bước lifecycle dùng chung; kiểm thử gọi trực tiếp khi tắt scheduler worker.
    public synchronized void processNext(){
        deadlines.expireDue(java.time.Instant.now());
        var claim=claimWork();
        if(claim==null)return;
        UUID id=claim.id();
        try {
            // Dùng phiên bản cấu hình của execution, không đọc lại binding đang active.
            var row=repository.configured(id,false);
            var settings=object(row.get("settings"));
            if(transport.persistent(settings)){
                UUID version=(UUID)row.get("connection_version_id");
                transport.connect(version,settings,this);
                transport.send(version,settings,object(row.get("correlation_data")),()->starting(id,claim.token()),()->written(id,claim.token()));
                return;
            }
            var response=transport.exchange(settings,object(row.get("correlation_data")),()->written(id,null));
            complete(id,response);
        } catch(ExecutionTransport.Failure e) {
            fail(id,claim.token(),e.notSent,e.code);
        } catch(Exception e) {
            fail(id,claim.token(),false,"PROCESSING_UNCERTAIN");
        }
    }
    @Scheduled(fixedDelay=1000)
    public void refreshConnections(){
        if(!enabled||!ready)return;
        // Binding có thể đổi lúc ứng dụng đang chạy; nối socket mới trước giao dịch đầu tiên.
        for(var row:repository.activePersistentRetailConnections())transport.connect((UUID)row.get("id"),object(row.get("settings")),this);
    }
    @jakarta.annotation.PreDestroy
    public synchronized void stop(){ ready=false; }

    private void starting(UUID id,UUID token){
        tx.executeWithoutResult(s->{
            var row=repository.configured(id,true);
            if(!"ACCEPTED".equals(row.get("delivery_status"))||!repository.ownsDispatch(id,token))throw new IllegalStateException("STALE_DISPATCH_CLAIM");
            int timeout=((Number)object(row.get("settings")).getOrDefault("responseTimeoutMs",3000)).intValue();
            repository.start(id,timeout,true);
            journal.outbound((UUID)row.get("connection_version_id"),id,transport.outboundTrace(object(row.get("correlation_data"))));
            journal.event(id,"SENDING",Map.of("connector",object(row.get("settings")).get("connector"),"persistent",true));
        });
    }

    @Override public void receive(UUID version,ExecutionTransport.Incoming incoming){
        lifecycle.receive(version,incoming);
    }

    @Override public void disconnected(UUID version){
        tx.executeWithoutResult(s->{
            var rows=repository.sending(version);
            for(var row:rows){
                UUID id=(UUID)row.get("id");
                repository.uncertain(id);
                journal.event(id,"CONNECTION_LOST",Map.of("automaticRetry",false));
            }
        });
    }

    private record Claim(UUID id,UUID token){}
    public UUID claim(){var claim=claimWork();return claim==null?null:claim.id();}
    private Claim claimWork(){
        return tx.execute(s->{
            var rows=repository.nextRetail();
            if(rows.isEmpty())return null;
            var e=rows.getFirst();UUID id=(UUID)e.get("id");
            if(!repository.available(e)){
                repository.notSent(id);
                journal.event(id,"FAILED_NOT_SENT",Map.of("reason","Dữ liệu thử hoặc kết nối đã vô hiệu hóa"));
                return null;
            }
            var settings=object(e.get("settings"));
            if(!Set.of("ISO8583_TCP_LAB","NAPAS_RETAIL_V1","ACQ_ISO8583_LAB_V1","SOURCE_RETAIL_DEMONSTRATION_V1","SOURCE_RETAIL_EXTERNAL_V1").contains(Objects.toString(settings.get("connector"),""))){
                repository.notSent(id);
                journal.event(id,"FAILED_NOT_SENT",Map.of("errorCode","TCP_CONNECTOR_REQUIRED","automaticRetry",false));
                return null;
            }
            boolean sourceRetail=RetailHandler.source(settings);
            boolean isNapas=sourceRetail||Set.of("NAPAS_RETAIL_V1","ACQ_ISO8583_LAB_V1").contains(settings.get("connector"));
            boolean isTcp="ISO8583_TCP_LAB".equals(settings.get("connector"))||isNapas;
            Map<String,Object> outbound;
            if(isTcp){
                if(sourceRetail)try{retail.validateRetailBinding(settings);}
                catch(RuntimeException invalid){
                    repository.notSent(id);
                    journal.event(id,"FAILED_NOT_SENT",Map.of("errorCode","PROTOCOL_PREPARATION_FAILED"));return null;
                }
                var instant=java.time.Instant.now();
                long reference;
                if(isNapas){
                    // Không quay vòng STAN trong cùng ngày UTC của ACQ; hết dải thì dừng trước I/O.
                    var counter=repository.nextStan(settings.get("acquiringInstitutionId"),instant);
                    if(counter.isEmpty()){
                        repository.notSent(id);
                        journal.event(id,"FAILED_NOT_SENT",Map.of("errorCode","STAN_EXHAUSTED"));return null;
                    }
                    reference=counter.getAsLong();
                }else reference=repository.nextLabReference();
                try {outbound=sourceRetail?retail.prepareRetail(settings,e,object(e.get("request_snapshot")),reference,instant):transport.prepareExecution(settings,e,object(e.get("request_snapshot")),reference,instant);}
                catch(Exception error){
                    repository.notSent(id);
                    journal.event(id,"FAILED_NOT_SENT",Map.of("errorCode","PROTOCOL_PREPARATION_FAILED"));return null;
                }
                repository.saveCorrelation(id,journal.encode(outbound));
            } else {
                outbound=transport.prepareExecution(settings,e,object(e.get("request_snapshot")),0,java.time.Instant.now());
                repository.saveCorrelation(id,journal.encode(outbound));
            }
            // Nhánh lâu dài chỉ bắt đầu deadline sau connect, ngay trước khi ghi frame.
            if(transport.persistent(settings))return new Claim(id,repository.reserveDispatch(id));
            repository.start(id,isTcp?((Number)settings.get("timeoutMs")).intValue()*2:((Number)settings.getOrDefault("timeoutMs",5000)).intValue(),false);
            journal.event(id,"SENDING",Map.of("connector",settings.get("connector")));
            journal.outbound((UUID)e.get("connection_version_id"),id,transport.outboundTrace(outbound));
            return new Claim(id,null);
        });
    }
    public void complete(UUID id,Map<String,Object> response){
        lifecycle.complete(id,response,java.time.Instant.now());
    }
    @SuppressWarnings("unchecked")
    private Map<String,Object> object(Object value){return (Map<String,Object>)journal.decode(value);}

    private void written(UUID id,UUID token){
        tx.executeWithoutResult(s->{
            var locked=repository.lock(id);
            if(token!=null&&!repository.ownsDispatch(id,token))return;
            boolean waiting="SENDING".equals(locked.get("delivery_status"));
            if(waiting)repository.waiting(id);
            repository.writeCompleted(id);
            repository.releaseDispatch(id);
            journal.event(id,waiting?"WAITING_RESPONSE":"WRITE_COMPLETED",Map.of("reason","Đã ghi frame TCP"));
        });
    }
    private void fail(UUID id,UUID token,boolean notSent,String code){
        tx.executeWithoutResult(s->{
            var current=repository.lock(id);
            if(token!=null&&!repository.ownsDispatch(id,token))return;
            if(!Set.of("ACCEPTED","SENDING","WAITING_RESPONSE").contains(current.get("delivery_status"))){repository.releaseDispatch(id);return;}
            // Callback cũ không được hủy quyền chuẩn bị của lần claim mới sau recovery.
            if("ACCEPTED".equals(current.get("delivery_status"))&&!repository.ownsDispatch(id,token))return;
            boolean definitelyNotSent=notSent||"ACCEPTED".equals(current.get("delivery_status"));
            String status=definitelyNotSent?"FAILED_NOT_SENT":Set.of("TCP_RESPONSE_TIMEOUT","MOCK_RESPONSE_TIMEOUT").contains(code)?"TIMED_OUT":"SENT_UNKNOWN";
            repository.fail(id,status,definitelyNotSent,code);
            repository.releaseDispatch(id);
            journal.event(id,status,Map.of("errorCode",code,"automaticRetry",false));
        });
    }
}
