package vn.acq.simulator.transaction;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Nhật ký chỉ thêm mới, tham gia cùng transaction với thay đổi execution. */
@Repository
public class ExecutionJournal {
    private final JdbcTemplate db;
    private final ObjectMapper json;
    public ExecutionJournal(JdbcTemplate db,ObjectMapper json){this.db=db;this.json=json;}

    public String encode(Object value){try{return json.writeValueAsString(value);}catch(Exception e){throw new IllegalStateException(e);}}
    public Object decode(Object value){try{return json.readValue(value.toString(),Object.class);}catch(Exception e){throw new IllegalStateException(e);}}

    @Transactional(propagation=Propagation.MANDATORY)
    public void event(UUID id,String type,Map<String,Object> details){
        db.update("INSERT INTO transaction_events(execution_id,event_type,occurred_at,details) VALUES (?,?,now(),?::jsonb)",id,type,encode(details));
    }
    public List<Map<String,Object>> timeline(UUID id){
        return db.queryForList("SELECT event_type,occurred_at,details FROM transaction_events WHERE execution_id=? ORDER BY id",id)
            .stream().map(e->Map.of("eventType",e.get("event_type"),"occurredAt",((Timestamp)e.get("occurred_at")).toInstant().toString(),"details",publicDetails(decode(e.get("details"))))).toList();
    }
    private Object publicDetails(Object details){
        // Lọc cả lịch sử JSON cũ, không sửa dữ liệu append-only đã lưu.
        if(details instanceof Map<?,?> map){var result=new LinkedHashMap<>(map);result.remove("additionalAmounts");return result;}
        return details;
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public UUID outbound(UUID version,UUID execution,Map<String,Object> redacted){
        UUID id=UUID.randomUUID();
        db.update("""
            INSERT INTO messages(id,environment,connection_version_id,execution_id,direction,redacted_fields,redaction_version,parse_status)
            VALUES (?,'MOCK',?,?,'OUTBOUND',?::jsonb,'v1','VALID')
            """,id,version,execution,encode(redacted));
        return id;
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public UUID inbound(UUID version,UUID execution,Instant received,Map<String,Object> redacted,String parseStatus){
        UUID id=UUID.randomUUID();
        db.update("""
            INSERT INTO messages(id,environment,connection_version_id,execution_id,direction,received_at,redacted_fields,redaction_version,parse_status)
            VALUES (?,'MOCK',?,?,'INBOUND',?,?::jsonb,'v1',?)
            """,id,version,execution,Timestamp.from(received),encode(redacted),parseStatus);
        return id;
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void processed(UUID message,UUID execution,String result){
        db.update("INSERT INTO message_processing_events(message_id,environment,execution_id,result) VALUES (?,'MOCK',?,?)",message,execution,result);
    }
    public Optional<Object> firstAppliedResponse(UUID execution){
        var rows=db.queryForList("""
            SELECT m.redacted_fields FROM messages m JOIN message_processing_events p ON p.message_id=m.id AND p.result='APPLIED'
            WHERE m.execution_id=? ORDER BY p.id LIMIT 1
            """,execution);
        return rows.isEmpty()?Optional.empty():Optional.of(decode(rows.getFirst().get("redacted_fields")));
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void closedSubmission(UUID user,String key){
        db.update("""
            INSERT INTO admin_audit_events(actor_id,entity_type,action,redacted_changes)
            VALUES (?,'submission','CLOSE_UNUSED_KEY',?::jsonb)
            """,user,encode(Map.of("idempotencyKey",key)));
    }
}
