package vn.acq.simulator;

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
    private final MockWay4Connector mock;
    private final boolean enabled;
    private volatile boolean ready=false;
    public ExecutionWorker(JdbcTemplate db,TransactionTemplate tx,ExecutionService service,MockWay4Connector mock,
                           @Value("${acq.worker-enabled:true}") boolean enabled){
        this.db=db;this.tx=tx;this.service=service;this.mock=mock;this.enabled=enabled;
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
            // Gọi adapter sau commit. Giao tiếp mạng thật sau này cũng nằm ngoài transaction DB.
            var response=mock.approveRetail();
            complete(id,response);
        } catch(Exception e) {
            tx.executeWithoutResult(s->{
                int changed=db.update("""
                    UPDATE transaction_executions SET delivery_status='SENT_UNKNOWN',review_status='REQUIRED'
                    WHERE id=? AND delivery_status IN ('SENDING','WAITING_RESPONSE')
                    """,id);
                if(changed>0)service.event(id,"SENT_UNKNOWN",Map.of("reason","Lỗi xử lý sau khi nhận quyền gửi"));
            });
        }
    }
    @jakarta.annotation.PreDestroy
    public synchronized void stop(){ ready=false; }

    public UUID claim(){
        return tx.execute(s->{
            var rows=db.queryForList("""
                SELECT e.* FROM transaction_executions e WHERE e.environment='MOCK'
                AND e.transaction_type='RETAIL' AND e.delivery_status='ACCEPTED'
                ORDER BY e.accepted_at LIMIT 1 FOR UPDATE SKIP LOCKED
                """);
            if(rows.isEmpty())return null;
            var e=rows.getFirst();UUID id=(UUID)e.get("id");
            var valid=db.queryForList("""
                SELECT t.id FROM terminals t JOIN merchants m ON m.id=t.merchant_id
                JOIN test_profiles p ON p.id=? JOIN connection_versions cv ON cv.id=?
                JOIN connection_profiles cp ON cp.id=cv.profile_id
                WHERE t.id=? AND t.active AND m.active AND p.active AND cp.active
                FOR SHARE OF t,m,p,cp
                """,e.get("source_profile_id"),e.get("connection_version_id"),e.get("terminal_id"));
            if(valid.isEmpty()){
                db.update("UPDATE transaction_executions SET delivery_status='FAILED_NOT_SENT' WHERE id=?",id);
                service.event(id,"FAILED_NOT_SENT",Map.of("reason","Dữ liệu thử hoặc kết nối đã vô hiệu hóa"));
                return null;
            }
            db.update("""
                UPDATE transaction_executions SET delivery_status='SENDING',business_outcome='UNKNOWN',
                send_started_at=now(),response_deadline_at=now()+interval '5 seconds' WHERE id=?
                """,id);
            db.update("INSERT INTO send_attempts(execution_id) VALUES (?)",id);
            service.event(id,"SENDING",Map.of("connector","MOCK_JSON"));
            db.update("""
                INSERT INTO messages(environment,connection_version_id,execution_id,direction,redacted_fields,
                    redaction_version,parse_status) VALUES ('MOCK',?,?,'OUTBOUND',?::jsonb,'v1','VALID')
                """,e.get("connection_version_id"),id,service.encode(Map.of("protocol","MOCK_JSON","transactionType","RETAIL",
                    "amountMinor",e.get("amount_minor").toString(),"currency",e.get("currency"))));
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
                UPDATE transaction_executions SET delivery_status='RESPONSE_RECEIVED',business_outcome='APPROVED',
                response_code='MOCK_APPROVED',response_received_at=clock_timestamp(),response_processed_at=clock_timestamp(),
                timed_out_at=CASE WHEN ? THEN coalesce(timed_out_at,response_deadline_at) ELSE timed_out_at END,
                late_response_received_at=CASE WHEN ? THEN clock_timestamp() ELSE late_response_received_at END,
                review_status=CASE WHEN ? THEN 'REQUIRED' ELSE review_status END WHERE id=?
                """,late,late,late,id);
            db.update("UPDATE send_attempts SET result='WRITE_COMPLETED',finished_at=now() WHERE execution_id=?",id);
            db.update("""
                INSERT INTO message_processing_events(message_id,environment,execution_id,result)
                VALUES (?,'MOCK',?,'APPLIED')
                """,messageId,id);
            service.event(id,late?"LATE_RESPONSE_RECEIVED":"RESPONSE_RECEIVED",response);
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
