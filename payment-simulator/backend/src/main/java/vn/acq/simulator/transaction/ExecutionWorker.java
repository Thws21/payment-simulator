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
public class ExecutionWorker {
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
                SELECT e.correlation_data,cv.settings FROM transaction_executions e
                JOIN connection_versions cv ON cv.id=e.connection_version_id WHERE e.id=?
                """,id);
            var settings=object(row.get("settings"));
            var response=transport.exchange(settings,object(row.get("correlation_data")),()->written(id));
            complete(id,response);
        } catch(RetailTransport.Failure e) {
            fail(id,e.notSent,e.code);
        } catch(Exception e) {
            fail(id,false,"PROCESSING_UNCERTAIN");
        }
    }
    @jakarta.annotation.PreDestroy
    public synchronized void stop(){ ready=false; }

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
            boolean isTcp="ISO8583_TCP_LAB".equals(settings.get("connector"));
            Map<String,Object> outbound;
            if(isTcp){
                long reference=db.queryForObject("SELECT nextval('lab_retail_reference_seq')",Long.class);
                outbound=transport.prepare(settings,((Number)e.get("amount_minor")).longValue(),e.get("currency").toString(),reference);
                db.update("UPDATE transaction_executions SET correlation_data=?::jsonb WHERE id=?",service.encode(outbound),id);
            } else outbound=transport.prepare(settings,((Number)e.get("amount_minor")).longValue(),e.get("currency").toString(),0);
            db.update("""
                UPDATE transaction_executions SET delivery_status='SENDING',business_outcome='UNKNOWN',
                send_started_at=now(),response_deadline_at=now()+(? * interval '1 millisecond') WHERE id=?
                """,isTcp?((Number)settings.get("timeoutMs")).intValue()*2:5000,id);
            db.update("INSERT INTO send_attempts(execution_id) VALUES (?)",id);
            service.event(id,"SENDING",Map.of("connector",settings.get("connector")));
            db.update("""
                INSERT INTO messages(environment,connection_version_id,execution_id,direction,redacted_fields,
                    redaction_version,parse_status) VALUES ('MOCK',?,?,'OUTBOUND',?::jsonb,'v1','VALID')
                """,e.get("connection_version_id"),id,service.encode(outbound));
            return id;
        });
    }
    public void complete(UUID id,Map<String,Object> response){
        tx.executeWithoutResult(s->{
            var e=db.queryForMap("SELECT * FROM transaction_executions WHERE id=? FOR UPDATE",id);
            if("RESPONSE_RECEIVED".equals(e.get("delivery_status")))return;
            boolean late=db.queryForObject("SELECT clock_timestamp()>response_deadline_at FROM transaction_executions WHERE id=?",Boolean.class,id);
            UUID messageId=UUID.randomUUID();
            db.update("""
                INSERT INTO messages(id,environment,connection_version_id,execution_id,direction,received_at,
                    redacted_fields,redaction_version,parse_status)
                VALUES (?,'MOCK',?,?,'INBOUND',clock_timestamp(),?::jsonb,'v1','VALID')
                """,messageId,e.get("connection_version_id"),id,service.encode(response));
            db.update("""
                UPDATE transaction_executions SET delivery_status='RESPONSE_RECEIVED',business_outcome=?,
                response_code=?,response_received_at=clock_timestamp(),response_processed_at=clock_timestamp(),
                timed_out_at=CASE WHEN ? THEN coalesce(timed_out_at,response_deadline_at) ELSE timed_out_at END,
                late_response_received_at=CASE WHEN ? THEN clock_timestamp() ELSE late_response_received_at END,
                review_status=CASE WHEN ? THEN 'REQUIRED' ELSE review_status END WHERE id=?
                """,response.get("businessOutcome"),response.get("responseCode"),late,late,
                    late || "UNKNOWN".equals(response.get("businessOutcome")),id);
            db.update("UPDATE send_attempts SET result='WRITE_COMPLETED',finished_at=now() WHERE execution_id=?",id);
            db.update("""
                INSERT INTO message_processing_events(message_id,environment,execution_id,result)
                VALUES (?,'MOCK',?,'APPLIED')
                """,messageId,id);
            service.event(id,late?"LATE_RESPONSE_RECEIVED":"RESPONSE_RECEIVED",response);
        });
    }
    @SuppressWarnings("unchecked")
    private Map<String,Object> object(Object value){return (Map<String,Object>)service.decode(value);}

    private void written(UUID id){
        tx.executeWithoutResult(s->{
            db.update("UPDATE transaction_executions SET delivery_status='WAITING_RESPONSE' WHERE id=?",id);
            db.update("UPDATE send_attempts SET result='WRITE_COMPLETED',finished_at=now() WHERE execution_id=?",id);
            service.event(id,"WAITING_RESPONSE",Map.of("reason","Đã ghi frame TCP, chờ phản hồi 0210"));
        });
    }
    private void fail(UUID id,boolean notSent,String code){
        tx.executeWithoutResult(s->{
            String status=notSent?"FAILED_NOT_SENT":"TCP_RESPONSE_TIMEOUT".equals(code)?"TIMED_OUT":"SENT_UNKNOWN";
            db.update("""
                UPDATE transaction_executions SET delivery_status=?,business_outcome=?,
                review_status=?,timed_out_at=CASE WHEN ?='TIMED_OUT' THEN clock_timestamp() ELSE timed_out_at END
                WHERE id=? AND delivery_status IN ('SENDING','WAITING_RESPONSE')
                """,status,notSent?"NOT_EVALUATED":"UNKNOWN",notSent?"NONE":"REQUIRED",status,id);
            // Nếu write đã hoàn tất, giữ bằng chứng đó dù không nhận được phản hồi.
            db.update("""
                UPDATE send_attempts SET result=CASE WHEN result='WRITE_COMPLETED' THEN result ELSE ? END,
                finished_at=now(),error_code=? WHERE execution_id=?
                """,notSent?"FAILED_NOT_SENT":"SENT_UNKNOWN",code,id);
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
