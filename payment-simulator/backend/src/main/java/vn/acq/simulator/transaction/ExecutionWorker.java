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
    private final vn.acq.simulator.transaction.port.BalanceResponseReader balances;
    private final boolean enabled;
    private volatile boolean ready=false;
    public ExecutionWorker(ExecutionRepository repository,TransactionTemplate tx,ExecutionJournal journal,ExecutionTransport transport,
                           @Value("${acq.worker-enabled:true}") boolean enabled,vn.acq.simulator.transaction.port.BalanceResponseReader balances){
        this.repository=repository;this.tx=tx;this.journal=journal;this.transport=transport;this.enabled=enabled;
        this.balances=balances;
    }
    @EventListener(ApplicationReadyEvent.class)
    public void recover(){
        // Chỉ chạy một instance trong Slice 1. Không phát lại lần đang gửi khi tiến trình cũ chết.
        tx.executeWithoutResult(s->{
            var interrupted=repository.interrupted();
            for(var row:interrupted){
                UUID id=(UUID)row.get("id");
                repository.uncertain(id);
                journal.event(id,"RECOVERY_SENT_UNKNOWN",Map.of("reason","Không phát lại khi khởi động lại"));
            }
        });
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
        expire();
        UUID id=claim();
        if(id==null)return;
        try {
            // Dùng phiên bản cấu hình của execution, không đọc lại binding đang active.
            var row=repository.configured(id,false);
            var settings=object(row.get("settings"));
            if(transport.persistent(settings)){
                UUID version=(UUID)row.get("connection_version_id");
                transport.connect(version,settings,this);
                transport.send(version,settings,object(row.get("correlation_data")),()->starting(id),()->written(id));
                return;
            }
            var response=transport.exchange(settings,object(row.get("correlation_data")),()->written(id));
            complete(id,response);
        } catch(ExecutionTransport.Failure e) {
            fail(id,e.notSent,e.code);
        } catch(Exception e) {
            fail(id,false,"PROCESSING_UNCERTAIN");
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

    private void starting(UUID id){
        tx.executeWithoutResult(s->{
            var row=repository.configured(id,true);
            if(!"ACCEPTED".equals(row.get("delivery_status")))throw new IllegalStateException("ALREADY_STARTED");
            int timeout=((Number)object(row.get("settings")).getOrDefault("responseTimeoutMs",3000)).intValue();
            repository.start(id,timeout,true);
            journal.outbound((UUID)row.get("connection_version_id"),id,transport.outboundTrace(object(row.get("correlation_data"))));
            journal.event(id,"SENDING",Map.of("connector",object(row.get("settings")).get("connector"),"persistent",true));
        });
    }

    @Override public void receive(UUID version,ExecutionTransport.Incoming incoming){
        tx.executeWithoutResult(s->{
            var rows=repository.correlation(version,incoming.correlationKey());
            UUID id=rows.size()==1?(UUID)rows.getFirst().get("id"):null;
            String reason=incoming.correlationKey()==null?"INVALID":"UNMATCHED";
            Map<String,Object> response=null;
            if(id!=null){
                var execution=rows.getFirst();
                if(!Set.of("ACCEPTED","FAILED_NOT_SENT").contains(execution.get("delivery_status"))){
                    try{response=incoming.validate(object(execution.get("correlation_data")));}
                    catch(Exception error){reason="INVALID";}
                }
            }
            if(response!=null){complete(id,response,incoming.receivedAt());return;}
            UUID message=journal.inbound(version,id,incoming.receivedAt(),incoming.trace(),"INVALID".equals(reason)?"INVALID":"VALID");
            journal.processed(message,id,reason);
            if(id!=null)journal.event(id,"RESPONSE_"+reason,Map.of("messageId",message));
        });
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

    public UUID claim(){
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
            boolean isNapas=Set.of("NAPAS_RETAIL_V1","ACQ_ISO8583_LAB_V1").contains(settings.get("connector"));
            boolean isTcp="ISO8583_TCP_LAB".equals(settings.get("connector"))||isNapas;
            Map<String,Object> outbound;
            if(isTcp){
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
                try {outbound=transport.prepareExecution(settings,e,object(e.get("request_snapshot")),reference,instant);}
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
            if(transport.persistent(settings))return id;
            repository.start(id,isTcp?((Number)settings.get("timeoutMs")).intValue()*2:((Number)settings.getOrDefault("timeoutMs",5000)).intValue(),false);
            journal.event(id,"SENDING",Map.of("connector",settings.get("connector")));
            journal.outbound((UUID)e.get("connection_version_id"),id,transport.outboundTrace(outbound));
            return id;
        });
    }
    public void complete(UUID id,Map<String,Object> response){
        complete(id,response,java.time.Instant.now());
    }
    private void complete(UUID id,Map<String,Object> response,java.time.Instant received){
        tx.executeWithoutResult(s->{
            var e=repository.lock(id);
            // DE54 rõ chỉ sống trong bộ nhớ để đọc số dư; journal/API giữ trace đã che.
            var publicResponse=publicResponse(response);
            boolean duplicate="RESPONSE_RECEIVED".equals(e.get("delivery_status"));
            boolean late=received.isAfter(((java.sql.Timestamp)e.get("response_deadline_at")).toInstant());
            UUID messageId=journal.inbound((UUID)e.get("connection_version_id"),id,received,publicResponse,"VALID");
            if(duplicate){
                boolean same=journal.firstAppliedResponse(id).filter(previous->Objects.equals(publicResponse(previous),publicResponse)).isPresent();
                if(!same)repository.review(id);
                journal.processed(messageId,id,same?"DUPLICATE":"CONFLICT");
                journal.event(id,same?"DUPLICATE_RESPONSE":"CONFLICTING_RESPONSE",Map.of("messageId",messageId));return;
            }
            repository.applyResponse(id,response,received,late);
            if("BALANCE_INQUIRY".equals(e.get("transaction_type"))){
                var result=balances.read(response);
                for(var balance:result.observations())repository.balance(id,messageId,balance.type(),balance.currency(),balance.amountMinor(),received);
                journal.event(id,"BALANCE_DATA_EVALUATED",Map.of("status",result.status()));
            }
            repository.writeCompleted(id);
            journal.processed(messageId,id,"APPLIED");
            if(late&&e.get("timed_out_at")==null)journal.event(id,"TIMED_OUT",Map.of("reason","Phản hồi đến sau deadline"));
            journal.event(id,late?"LATE_RESPONSE_RECEIVED":"RESPONSE_RECEIVED",publicResponse);
        });
    }
    @SuppressWarnings("unchecked")
    private Map<String,Object> publicResponse(Object value){
        var response=(Map<String,Object>)value;
        var result=new LinkedHashMap<String,Object>(response);var amounts=result.remove("additionalAmounts");
        // JSON mock không có digest wire; giữ fingerprint để nhận ra số dư mâu thuẫn, kể cả lịch sử cũ.
        if(amounts!=null&&!result.containsKey("responseDigest"))try{
            result.put("balanceDataDigest",HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(amounts.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8))));
        }catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
        return result;
    }
    @SuppressWarnings("unchecked")
    private Map<String,Object> object(Object value){return (Map<String,Object>)journal.decode(value);}

    private void written(UUID id){
        tx.executeWithoutResult(s->{
            var locked=repository.lock(id);
            boolean waiting="SENDING".equals(locked.get("delivery_status"));
            if(waiting)repository.waiting(id);
            repository.writeCompleted(id);
            journal.event(id,waiting?"WAITING_RESPONSE":"WRITE_COMPLETED",Map.of("reason","Đã ghi frame TCP"));
        });
    }
    private void fail(UUID id,boolean notSent,String code){
        tx.executeWithoutResult(s->{
            var current=repository.lock(id);
            if(!Set.of("ACCEPTED","SENDING","WAITING_RESPONSE").contains(current.get("delivery_status")))return;
            boolean definitelyNotSent=notSent||"ACCEPTED".equals(current.get("delivery_status"));
            String status=definitelyNotSent?"FAILED_NOT_SENT":Set.of("TCP_RESPONSE_TIMEOUT","MOCK_RESPONSE_TIMEOUT").contains(code)?"TIMED_OUT":"SENT_UNKNOWN";
            repository.fail(id,status,definitelyNotSent,code);
            journal.event(id,status,Map.of("errorCode",code,"automaticRetry",false));
        });
    }
    private void expire(){
        tx.executeWithoutResult(s->{
            var rows=repository.expiredRetail();
            for(var row:rows){
                UUID id=(UUID)row.get("id");
                repository.timedOut(id);
                journal.event(id,"TIMED_OUT",Map.of("reason","Hết thời gian chờ tại ACQ"));
            }
        });
    }
}
