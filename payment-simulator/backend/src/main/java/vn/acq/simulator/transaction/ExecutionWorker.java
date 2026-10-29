package vn.acq.simulator.transaction;

import vn.acq.simulator.transaction.port.RetailTransport;

import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
public class ExecutionWorker implements RetailTransport.Receiver {
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final ExecutionService service;
    private final RetailTransport transport;
    private final boolean enabled;
    private volatile boolean ready=false;
    public ExecutionWorker(JdbcTemplate db,TransactionTemplate tx,ExecutionService service,RetailTransport transport,
                           @Value("${acq.worker-enabled:true}") boolean enabled){
        this.db=db;this.tx=tx;this.service=service;this.transport=transport;this.enabled=enabled;
    }
    @EventListener(ApplicationReadyEvent.class)
    public void recover(){
        // Chỉ chạy một instance trong Slice 1. Không phát lại lần đang gửi khi tiến trình cũ chết.
        tx.executeWithoutResult(s->{
            var interrupted=db.queryForList("""
                SELECT id FROM transaction_executions WHERE environment='MOCK' AND transaction_type='RETAIL'
                AND delivery_status IN ('SENDING','WAITING_RESPONSE') FOR UPDATE
                """);
            for(var row:interrupted){
                UUID id=(UUID)row.get("id");
                db.update("UPDATE transaction_executions SET delivery_status='SENT_UNKNOWN',review_status='REQUIRED' WHERE id=?",id);
                service.event(id,"RECOVERY_SENT_UNKNOWN",Map.of("reason","Không phát lại khi khởi động lại"));
            }
        });
        for(var row:db.queryForList("""
            SELECT c.id,c.settings FROM connection_versions c WHERE c.settings->>'persistent'='true'
            AND (EXISTS(SELECT 1 FROM active_configuration_bindings b WHERE b.connection_version_id=c.id)
              OR EXISTS(SELECT 1 FROM transaction_executions e WHERE e.connection_version_id=c.id))
            """)){
            transport.connect((UUID)row.get("id"),object(row.get("settings")),this);
        }
        ready=true;
    }
    @Scheduled(fixedDelay=200)
    public synchronized void tick(){
        if(!enabled || !ready)return;
        expire();
        UUID id=claim();
        if(id==null)return;
        try {
            // Dùng phiên bản cấu hình của execution, không đọc lại binding đang active.
            var row=db.queryForMap("""
                SELECT e.correlation_data,e.connection_version_id,cv.settings FROM transaction_executions e
                JOIN connection_versions cv ON cv.id=e.connection_version_id WHERE e.id=?
                """,id);
            var settings=object(row.get("settings"));
            if(transport.persistent(settings)){
                UUID version=(UUID)row.get("connection_version_id");
                transport.connect(version,settings,this);
                transport.send(version,settings,object(row.get("correlation_data")),()->starting(id),()->written(id));
                return;
            }
            var response=transport.exchange(settings,object(row.get("correlation_data")),()->written(id));
            complete(id,response);
        } catch(RetailTransport.Failure e) {
            fail(id,e.notSent,e.code);
        } catch(Exception e) {
            fail(id,false,"PROCESSING_UNCERTAIN");
        }
    }
    @Scheduled(fixedDelay=1000)
    public void refreshConnections(){
        if(!enabled||!ready)return;
        // Binding có thể đổi lúc ứng dụng đang chạy; nối socket mới trước giao dịch đầu tiên.
        for(var row:db.queryForList("""
            SELECT DISTINCT c.id,c.settings FROM connection_versions c
            JOIN active_configuration_bindings b ON b.connection_version_id=c.id
            JOIN connection_profiles p ON p.id=c.profile_id
            WHERE b.environment='MOCK' AND b.transaction_type='RETAIL' AND p.active
            AND c.settings->>'persistent'='true'
            """))transport.connect((UUID)row.get("id"),object(row.get("settings")),this);
    }
    @jakarta.annotation.PreDestroy
    public synchronized void stop(){ ready=false; }

    private void starting(UUID id){
        tx.executeWithoutResult(s->{
            var row=db.queryForMap("SELECT e.*,cv.settings FROM transaction_executions e JOIN connection_versions cv ON cv.id=e.connection_version_id WHERE e.id=? FOR UPDATE OF e",id);
            if(!"ACCEPTED".equals(row.get("delivery_status")))throw new IllegalStateException("ALREADY_STARTED");
            int timeout=((Number)object(row.get("settings")).getOrDefault("responseTimeoutMs",3000)).intValue();
            db.update("""
                UPDATE transaction_executions SET delivery_status='SENDING',business_outcome='UNKNOWN',
                send_started_at=clock_timestamp(),response_deadline_at=clock_timestamp()+(? * interval '1 millisecond') WHERE id=?
                """,timeout,id);
            db.update("INSERT INTO send_attempts(execution_id) VALUES (?)",id);
            db.update("""
                INSERT INTO messages(environment,connection_version_id,execution_id,direction,redacted_fields,redaction_version,parse_status)
                VALUES ('MOCK',?,?,'OUTBOUND',?::jsonb,'v1','VALID')
                """,row.get("connection_version_id"),id,service.encode(transport.outboundTrace(object(row.get("correlation_data")))));
            service.event(id,"SENDING",Map.of("connector","NAPAS_RETAIL_V1","persistent",true));
        });
    }

    @Override public void receive(UUID version,RetailTransport.Incoming incoming){
        tx.executeWithoutResult(s->{
            var rows=incoming.correlationKey()==null?List.<Map<String,Object>>of():db.queryForList("""
                SELECT * FROM transaction_executions WHERE environment='MOCK' AND connection_version_id=?
                AND correlation_data->'verification'->>'key'=? FOR UPDATE
                """,version,incoming.correlationKey());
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
            UUID message=UUID.randomUUID();
            db.update("""
                INSERT INTO messages(id,environment,connection_version_id,execution_id,direction,received_at,redacted_fields,redaction_version,parse_status)
                VALUES (?,'MOCK',?,?,'INBOUND',?,?::jsonb,'v1',?)
                """,message,version,id,java.sql.Timestamp.from(incoming.receivedAt()),service.encode(incoming.trace()),"INVALID".equals(reason)?"INVALID":"VALID");
            db.update("INSERT INTO message_processing_events(message_id,environment,execution_id,result) VALUES (?,'MOCK',?,?)",message,id,reason);
            if(id!=null)service.event(id,"RESPONSE_"+reason,Map.of("messageId",message));
        });
    }

    @Override public void disconnected(UUID version){
        tx.executeWithoutResult(s->{
            var rows=db.queryForList("SELECT id FROM transaction_executions WHERE connection_version_id=? AND delivery_status IN ('SENDING','WAITING_RESPONSE') FOR UPDATE",version);
            for(var row:rows){
                UUID id=(UUID)row.get("id");
                db.update("UPDATE transaction_executions SET delivery_status='SENT_UNKNOWN',review_status='REQUIRED' WHERE id=?",id);
                service.event(id,"CONNECTION_LOST",Map.of("automaticRetry",false));
            }
        });
    }

    public UUID claim(){
        return tx.execute(s->{
            var rows=db.queryForList("""
                SELECT e.*,cv.settings FROM transaction_executions e
                JOIN connection_versions cv ON cv.id=e.connection_version_id WHERE e.environment='MOCK'
                AND e.transaction_type='RETAIL' AND e.delivery_status='ACCEPTED'
                ORDER BY e.accepted_at LIMIT 1 FOR UPDATE OF e SKIP LOCKED
                """);
            if(rows.isEmpty())return null;
            var e=rows.getFirst();UUID id=(UUID)e.get("id");
            // Profile vẫn được khóa riêng: PostgreSQL không cho khóa phía nullable của LEFT JOIN.
            boolean profileAvailable=e.get("source_profile_id")==null || !db.queryForList(
                "SELECT id FROM test_profiles WHERE id=? AND active FOR SHARE",e.get("source_profile_id")).isEmpty();
            var valid=db.queryForList("""
                SELECT t.id FROM terminals t JOIN merchants m ON m.id=t.merchant_id
                LEFT JOIN test_profiles p ON p.id=? JOIN connection_versions cv ON cv.id=?
                JOIN connection_profiles cp ON cp.id=cv.profile_id
                WHERE t.id=? AND t.active AND m.active AND (p.active OR p.id IS NULL) AND cp.active
                FOR SHARE OF t,m,cp
                """,e.get("source_profile_id"),e.get("connection_version_id"),e.get("terminal_id"));
            if(valid.isEmpty() || !profileAvailable){
                db.update("UPDATE transaction_executions SET delivery_status='FAILED_NOT_SENT' WHERE id=?",id);
                service.event(id,"FAILED_NOT_SENT",Map.of("reason","Dữ liệu thử hoặc kết nối đã vô hiệu hóa"));
                return null;
            }
            var settings=object(e.get("settings"));
            boolean isNapas="NAPAS_RETAIL_V1".equals(settings.get("connector"));
            boolean isTcp="ISO8583_TCP_LAB".equals(settings.get("connector"))||isNapas;
            Map<String,Object> outbound;
            if(isTcp){
                var instant=java.time.Instant.now();
                long reference;
                if(isNapas){
                    // Không quay vòng STAN trong cùng ngày UTC của ACQ; hết dải thì dừng trước I/O.
                    var counters=db.queryForList("""
                        INSERT INTO napas_stan_counters(acquirer,utc_day,last_value) VALUES (?,?,1)
                        ON CONFLICT(acquirer,utc_day) DO UPDATE SET last_value=napas_stan_counters.last_value+1
                        WHERE napas_stan_counters.last_value<999999 RETURNING last_value
                        """,settings.get("acquiringInstitutionId"),java.sql.Date.valueOf(instant.atZone(java.time.ZoneOffset.UTC).toLocalDate()));
                    if(counters.isEmpty()){
                        db.update("UPDATE transaction_executions SET delivery_status='FAILED_NOT_SENT' WHERE id=?",id);
                        service.event(id,"FAILED_NOT_SENT",Map.of("errorCode","STAN_EXHAUSTED"));return null;
                    }
                    reference=((Number)counters.getFirst().get("last_value")).longValue();
                }else reference=db.queryForObject("SELECT nextval('lab_retail_reference_seq')",Long.class);
                try {outbound=transport.prepareExecution(settings,e,object(e.get("request_snapshot")),reference,instant);}
                catch(Exception error){
                    db.update("UPDATE transaction_executions SET delivery_status='FAILED_NOT_SENT' WHERE id=?",id);
                    service.event(id,"FAILED_NOT_SENT",Map.of("errorCode","PROTOCOL_PREPARATION_FAILED"));return null;
                }
                db.update("UPDATE transaction_executions SET correlation_data=?::jsonb WHERE id=?",service.encode(outbound),id);
            } else outbound=transport.prepare(settings,((Number)e.get("amount_minor")).longValue(),e.get("currency").toString(),0);
            // Nhánh lâu dài chỉ bắt đầu deadline sau connect, ngay trước khi ghi frame.
            if(transport.persistent(settings))return id;
            db.update("""
                UPDATE transaction_executions SET delivery_status='SENDING',business_outcome='UNKNOWN',
                send_started_at=now(),response_deadline_at=now()+(? * interval '1 millisecond') WHERE id=?
                """,isTcp?((Number)settings.get("timeoutMs")).intValue()*2:5000,id);
            db.update("INSERT INTO send_attempts(execution_id) VALUES (?)",id);
            service.event(id,"SENDING",Map.of("connector",settings.get("connector")));
            db.update("""
                INSERT INTO messages(environment,connection_version_id,execution_id,direction,redacted_fields,
                    redaction_version,parse_status) VALUES ('MOCK',?,?,'OUTBOUND',?::jsonb,'v1','VALID')
                """,e.get("connection_version_id"),id,service.encode(transport.outboundTrace(outbound)));
            return id;
        });
    }
    public void complete(UUID id,Map<String,Object> response){
        complete(id,response,java.time.Instant.now());
    }
    private void complete(UUID id,Map<String,Object> response,java.time.Instant received){
        tx.executeWithoutResult(s->{
            var e=db.queryForMap("SELECT * FROM transaction_executions WHERE id=? FOR UPDATE",id);
            boolean duplicate="RESPONSE_RECEIVED".equals(e.get("delivery_status"));
            boolean late=received.isAfter(((java.sql.Timestamp)e.get("response_deadline_at")).toInstant());
            UUID messageId=UUID.randomUUID();
            db.update("""
                INSERT INTO messages(id,environment,connection_version_id,execution_id,direction,received_at,
                    redacted_fields,redaction_version,parse_status)
                VALUES (?,'MOCK',?,?,'INBOUND',?,?::jsonb,'v1','VALID')
                """,messageId,e.get("connection_version_id"),id,java.sql.Timestamp.from(received),service.encode(response));
            if(duplicate){
                var previous=db.queryForList("SELECT m.redacted_fields FROM messages m JOIN message_processing_events p ON p.message_id=m.id AND p.result='APPLIED' WHERE m.execution_id=? ORDER BY p.id LIMIT 1",id);
                boolean same=!previous.isEmpty()&&Objects.equals(object(previous.getFirst().get("redacted_fields")),response);
                if(!same)db.update("UPDATE transaction_executions SET review_status='REQUIRED' WHERE id=?",id);
                db.update("INSERT INTO message_processing_events(message_id,environment,execution_id,result) VALUES (?,'MOCK',?,?)",messageId,id,same?"DUPLICATE":"CONFLICT");
                service.event(id,same?"DUPLICATE_RESPONSE":"CONFLICTING_RESPONSE",Map.of("messageId",messageId));return;
            }
            db.update("""
                UPDATE transaction_executions SET delivery_status='RESPONSE_RECEIVED',business_outcome=?,
                response_code=?,response_received_at=?,response_processed_at=clock_timestamp(),
                timed_out_at=CASE WHEN ? THEN coalesce(timed_out_at,response_deadline_at) ELSE timed_out_at END,
                late_response_received_at=CASE WHEN ? THEN ? ELSE late_response_received_at END,
                review_status=CASE WHEN ? THEN 'REQUIRED' ELSE review_status END WHERE id=?
                """,response.get("businessOutcome"),response.get("responseCode"),java.sql.Timestamp.from(received),late,late,java.sql.Timestamp.from(received),
                    late || "UNKNOWN".equals(response.get("businessOutcome")),id);
            db.update("UPDATE send_attempts SET result='WRITE_COMPLETED',finished_at=now() WHERE execution_id=?",id);
            db.update("""
                INSERT INTO message_processing_events(message_id,environment,execution_id,result)
                VALUES (?,'MOCK',?,'APPLIED')
                """,messageId,id);
            if(late&&e.get("timed_out_at")==null)service.event(id,"TIMED_OUT",Map.of("reason","Phản hồi đến sau deadline"));
            service.event(id,late?"LATE_RESPONSE_RECEIVED":"RESPONSE_RECEIVED",response);
        });
    }
    @SuppressWarnings("unchecked")
    private Map<String,Object> object(Object value){return (Map<String,Object>)service.decode(value);}

    private void written(UUID id){
        tx.executeWithoutResult(s->{
            var locked=db.queryForMap("SELECT delivery_status FROM transaction_executions WHERE id=? FOR UPDATE",id);
            boolean waiting="SENDING".equals(locked.get("delivery_status"));
            if(waiting)db.update("UPDATE transaction_executions SET delivery_status='WAITING_RESPONSE' WHERE id=?",id);
            db.update("UPDATE send_attempts SET result='WRITE_COMPLETED',finished_at=now() WHERE execution_id=?",id);
            service.event(id,waiting?"WAITING_RESPONSE":"WRITE_COMPLETED",Map.of("reason","Đã ghi frame TCP"));
        });
    }
    private void fail(UUID id,boolean notSent,String code){
        tx.executeWithoutResult(s->{
            var current=db.queryForMap("SELECT delivery_status FROM transaction_executions WHERE id=? FOR UPDATE",id);
            if(!Set.of("ACCEPTED","SENDING","WAITING_RESPONSE").contains(current.get("delivery_status")))return;
            boolean definitelyNotSent=notSent||"ACCEPTED".equals(current.get("delivery_status"));
            String status=definitelyNotSent?"FAILED_NOT_SENT":"TCP_RESPONSE_TIMEOUT".equals(code)?"TIMED_OUT":"SENT_UNKNOWN";
            db.update("""
                UPDATE transaction_executions SET delivery_status=?,business_outcome=?,
                review_status=?,timed_out_at=CASE WHEN ?='TIMED_OUT' THEN clock_timestamp() ELSE timed_out_at END
                WHERE id=? AND delivery_status IN ('ACCEPTED','SENDING','WAITING_RESPONSE')
                """,status,definitelyNotSent?"NOT_EVALUATED":"UNKNOWN",definitelyNotSent?"NONE":"REQUIRED",status,id);
            // Nếu write đã hoàn tất, giữ bằng chứng đó dù không nhận được phản hồi.
            db.update("""
                UPDATE send_attempts SET result=CASE WHEN result='WRITE_COMPLETED' THEN result ELSE ? END,
                finished_at=now(),error_code=? WHERE execution_id=?
                """,definitelyNotSent?"FAILED_NOT_SENT":"SENT_UNKNOWN",code,id);
            service.event(id,status,Map.of("errorCode",code,"automaticRetry",false));
        });
    }
    private void expire(){
        tx.executeWithoutResult(s->{
            var rows=db.queryForList("""
                SELECT id FROM transaction_executions WHERE environment='MOCK' AND transaction_type='RETAIL'
                AND delivery_status IN ('SENDING','WAITING_RESPONSE','SENT_UNKNOWN')
                AND response_deadline_at<now() FOR UPDATE SKIP LOCKED
                """);
            for(var row:rows){
                UUID id=(UUID)row.get("id");
                db.update("UPDATE transaction_executions SET delivery_status='TIMED_OUT',timed_out_at=response_deadline_at WHERE id=?",id);
                service.event(id,"TIMED_OUT",Map.of("reason","Hết thời gian chờ tại ACQ"));
            }
        });
    }
}
