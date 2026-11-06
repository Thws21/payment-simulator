package vn.acq.simulator.transaction;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** SQL của execution; lifecycle sở hữu ranh giới transaction và quyết định trạng thái. */
@Repository
public class ExecutionRepository {
    private final JdbcTemplate db;
    public ExecutionRepository(JdbcTemplate db){this.db=db;}
    public List<Map<String,Object>> activeBusinessTerminals(UUID id,String type){return db.queryForList("""
        SELECT t.*,m.code AS merchant_code,m.name AS merchant_name,m.communication_code AS merchant_communication_code
        FROM terminals t LEFT JOIN merchants m ON m.id=t.merchant_id
        WHERE t.id=? AND t.environment='MOCK' AND t.active
        AND (t.terminal_type='ATM' OR m.active) AND (?<>'CASH' OR t.terminal_type='ATM')
        FOR SHARE OF t
        """,id,type);}
    public List<Map<String,Object>> activeBindings(String type){return db.queryForList("""
        SELECT b.*,cv.settings FROM active_configuration_bindings b
        JOIN connection_versions cv ON cv.id=b.connection_version_id JOIN connection_profiles cp ON cp.id=cv.profile_id
        WHERE b.environment='MOCK' AND b.transaction_type=? AND cp.active FOR SHARE OF b,cp
        """,type);}
    public void insertBusiness(UUID id,UUID user,String key,String hash,ExecutionService.Create r,
            UUID profile,Map<String,Object> terminal,Map<String,Object> binding,String snapshot,Object note){
        db.update("""
            INSERT INTO transaction_executions(id,environment,transaction_type,requested_by,idempotency_key,request_hash,
                source_profile_id,terminal_id,terminal_type,connection_version_id,message_template_version_id,
                amount_minor,currency,request_snapshot,note,business_outcome,cash_outcome,card_input_id)
            VALUES (?,'MOCK',?,?,?,?,?,?,?,?,?,?,'VND',?::jsonb,?,'NOT_EVALUATED',?,?)
            """,id,r.transactionType(),user,key,hash,profile,r.terminalId(),terminal.get("terminal_type"),
            binding.get("connection_version_id"),binding.get("message_template_version_id"),r.amountMinor()==null?null:Long.valueOf(r.amountMinor()),snapshot,note,
            "CASH".equals(r.transactionType())?"NOT_ATTEMPTED":null,r.cardInputId());
    }
    public Map<String,Object> lockOwned(UUID id,UUID user){
        var rows=db.queryForList("SELECT * FROM transaction_executions WHERE id=? AND requested_by=? FOR UPDATE",id,user);
        if(rows.isEmpty())throw new vn.acq.simulator.common.exception.ApiException(404,"EXECUTION_NOT_FOUND","Không tìm thấy giao dịch thuộc quyền thao tác");
        return rows.getFirst();
    }
    public Map<String,Object> reversalBinding(UUID version,boolean lock){
        var rows=db.queryForList("""
            SELECT b.*,p.rules FROM reversal_configuration_bindings b
            JOIN reversal_policy_versions p ON p.id=b.reversal_policy_version_id
            JOIN connection_versions c ON c.id=b.original_connection_version_id
            WHERE b.environment='MOCK' AND b.original_connection_version_id=? AND c.settings->>'connector' ='ACQ_ISO8583_LAB_V1'
            """+(lock?" FOR SHARE OF b":""),version);
        return rows.isEmpty()?Map.of():rows.getFirst();
    }
    public UUID reversalId(UUID original){var rows=db.queryForList("SELECT id FROM transaction_executions WHERE original_execution_id=?",original);return rows.isEmpty()?null:(UUID)rows.getFirst().get("id");}
    public void insertReversal(UUID id,UUID user,String key,String hash,Map<String,Object> original,String reason,Map<String,Object> binding,String snapshot){
        db.update("""
            INSERT INTO transaction_executions(id,environment,transaction_type,requested_by,idempotency_key,request_hash,
                original_execution_id,reversal_reason,reversal_policy_version_id,source_profile_id,terminal_id,terminal_type,
                connection_version_id,message_template_version_id,amount_minor,currency,request_snapshot,reversal_outcome)
            VALUES (?,'MOCK','REVERSAL',?,?,?,?,?,?,?,?,?,?,?,?,?,?::jsonb,'NOT_EVALUATED')
            """,id,user,key,hash,original.get("id"),reason,binding.get("reversal_policy_version_id"),original.get("source_profile_id"),
            original.get("terminal_id"),original.get("terminal_type"),original.get("connection_version_id"),binding.get("message_template_version_id"),original.get("amount_minor"),original.get("currency"),snapshot);
    }
    public void cashOutcome(UUID id,String outcome){db.update("UPDATE transaction_executions SET cash_outcome=? WHERE id=?",outcome,id);}
    public void balance(UUID id,UUID message,String type,String currency,long amount,Instant at){db.update("""
        INSERT INTO balance_observations(execution_id,message_id,environment,balance_type,currency,amount_minor,observed_at)
        VALUES (?,?,'MOCK',?,?,?,?)
        """,id,message,type,currency,amount,Timestamp.from(at));}
    public List<Map<String,Object>> balances(UUID id){return db.queryForList("""
        SELECT balance_type AS "balanceType",currency,amount_minor::text AS "amountMinor",observed_at AS "observedAt"
        FROM balance_observations WHERE execution_id=? ORDER BY balance_type
        """,id).stream().map(row->{row.put("observedAt",((Timestamp)row.get("observedAt")).toInstant().toString());return row;}).toList();}
    public String balanceDataStatus(UUID id){var rows=db.queryForList("SELECT details->>'status' AS status FROM transaction_events WHERE execution_id=? AND event_type='BALANCE_DATA_EVALUATED' ORDER BY id DESC LIMIT 1",id);return rows.isEmpty()?"NOT_AVAILABLE":rows.getFirst().get("status").toString();}
    public void lockSubmission(UUID user,String key){db.queryForObject("SELECT pg_advisory_xact_lock(hashtextextended(?,0))",Object.class,user+":"+key);}
    public List<Map<String,Object>> submission(UUID user,String key){return db.queryForList("SELECT id,request_hash FROM transaction_executions WHERE requested_by=? AND idempotency_key=?",user,key);}
    public boolean closed(UUID user,String key){return Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM closed_submission_keys WHERE requested_by=? AND idempotency_key=?)",Boolean.class,user,key));}
    public boolean close(UUID user,String key){return db.update("INSERT INTO closed_submission_keys(requested_by,idempotency_key) VALUES (?,?) ON CONFLICT DO NOTHING",user,key)>0;}
    public List<Map<String,Object>> activeProfiles(UUID id){return id==null?List.of():db.queryForList("SELECT * FROM test_profiles WHERE id=? AND environment='MOCK' AND active FOR SHARE",id);}
    public List<Map<String,Object>> activeRetailTerminals(UUID id){return db.queryForList("""
        SELECT t.*,m.code AS merchant_code,m.name AS merchant_name,m.communication_code AS merchant_communication_code
        FROM terminals t JOIN merchants m ON m.id=t.merchant_id
        WHERE t.id=? AND t.environment='MOCK' AND t.terminal_type='POS' AND t.active AND m.active FOR SHARE OF t,m
        """,id);}
    public List<Map<String,Object>> activeRetailBindings(){return db.queryForList("""
        SELECT b.*,cv.settings FROM active_configuration_bindings b
        JOIN connection_versions cv ON cv.id=b.connection_version_id JOIN connection_profiles cp ON cp.id=cv.profile_id
        WHERE b.environment='MOCK' AND b.transaction_type='RETAIL' AND cp.active FOR SHARE OF b,cp
        """);}
    public void insertRetail(UUID id,UUID user,String key,String hash,UUID profile,ExecutionService.Create request,
            Map<String,Object> binding,String snapshot,Object note){
        db.update("""
            INSERT INTO transaction_executions(id,environment,transaction_type,requested_by,idempotency_key,
            request_hash,source_profile_id,terminal_id,terminal_type,connection_version_id,
            message_template_version_id,amount_minor,currency,request_snapshot,note,business_outcome,card_input_id)
            VALUES (?,'MOCK','RETAIL',?,?,?,?,?,'POS',?,?,?,'VND',?::jsonb,?,'NOT_EVALUATED',?)
            """,id,user,key,hash,profile,request.terminalId(),binding.get("connection_version_id"),
            binding.get("message_template_version_id"),Long.parseLong(request.amountMinor()),snapshot,note,request.cardInputId());
    }
    public List<Map<String,Object>> owned(UUID id,UUID user,boolean admin){return db.queryForList("SELECT * FROM transaction_executions WHERE id=? AND (requested_by=? OR ?)",id,user,admin);}
    private static final String FILTER=" WHERE (requested_by=? OR ?) AND (?::text IS NULL OR environment=?) AND (?::text IS NULL OR transaction_type=?) AND (?::text IS NULL OR terminal_type=?)";
    public long count(UUID user,boolean admin,String environment,String type,String terminalType){return db.queryForObject("SELECT count(*) FROM transaction_executions"+FILTER,Long.class,user,admin,environment,environment,type,type,terminalType,terminalType);}
    public List<Map<String,Object>> history(UUID user,boolean admin,String environment,String type,String terminalType,int page,int size){
        return db.queryForList("SELECT * FROM transaction_executions"+FILTER+" ORDER BY accepted_at DESC,id DESC LIMIT ? OFFSET ?",user,admin,environment,environment,type,type,terminalType,terminalType,size,(long)page*size);
    }
    public List<Map<String,Object>> interrupted(){return db.queryForList("""
        SELECT id FROM transaction_executions WHERE environment='MOCK'
        AND delivery_status IN ('SENDING','WAITING_RESPONSE') FOR UPDATE
        """);}
    public void uncertain(UUID id){
        db.update("UPDATE transaction_executions SET delivery_status='SENT_UNKNOWN',review_status='REQUIRED' WHERE id=?",id);
        // Giữ bằng chứng ghi hoàn tất nếu đã có; chỉ chốt lần ghi còn dang dở.
        db.update("UPDATE send_attempts SET result='SENT_UNKNOWN',finished_at=clock_timestamp(),error_code=coalesce(error_code,'IO_UNCERTAIN') WHERE execution_id=? AND result='STARTED'",id);
    }
    public UUID reserveDispatch(UUID id){UUID token=UUID.randomUUID();db.update("INSERT INTO execution_dispatch_claims(execution_id,token) VALUES (?,?)",id,token);return token;}
    public boolean ownsDispatch(UUID id,UUID token){return token!=null&&Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM execution_dispatch_claims WHERE execution_id=? AND token=?)",Boolean.class,id,token));}
    public void releaseDispatch(UUID id){db.update("DELETE FROM execution_dispatch_claims WHERE execution_id=?",id);}
    public List<Map<String,Object>> unattemptedClaims(){return db.queryForList("""
        SELECT e.id FROM transaction_executions e JOIN execution_dispatch_claims c ON c.execution_id=e.id
        WHERE e.delivery_status='ACCEPTED' AND e.send_started_at IS NULL
        AND NOT EXISTS(SELECT 1 FROM send_attempts a WHERE a.execution_id=e.id) FOR UPDATE OF e
        """);}
    public List<Map<String,Object>> persistentConnections(){return db.queryForList("""
        SELECT c.id,c.settings FROM connection_versions c WHERE c.settings->>'persistent'='true'
        AND (EXISTS(SELECT 1 FROM active_configuration_bindings b WHERE b.connection_version_id=c.id)
          OR EXISTS(SELECT 1 FROM transaction_executions e WHERE e.connection_version_id=c.id))
        """);}
    public List<Map<String,Object>> activePersistentRetailConnections(){return db.queryForList("""
        SELECT DISTINCT c.id,c.settings FROM connection_versions c
        JOIN active_configuration_bindings b ON b.connection_version_id=c.id JOIN connection_profiles p ON p.id=c.profile_id
        WHERE b.environment='MOCK' AND p.active AND c.settings->>'persistent'='true'
        """);}
    public Map<String,Object> configured(UUID id,boolean lock){return db.queryForMap("SELECT e.*,cv.settings FROM transaction_executions e JOIN connection_versions cv ON cv.id=e.connection_version_id WHERE e.id=?"+(lock?" FOR UPDATE OF e":""),id);}
    public Map<String,Object> lock(UUID id){return db.queryForMap("SELECT * FROM transaction_executions WHERE id=? FOR UPDATE",id);}
    public void start(UUID id,int timeout,boolean persistent){
        // Deadline và thời điểm nhận cùng dùng đồng hồ ACQ, tránh lệch đồng hồ DB/host.
        Instant started=Instant.now();
        db.update("UPDATE transaction_executions SET delivery_status='SENDING',business_outcome=CASE WHEN transaction_type='REVERSAL' THEN NULL ELSE 'UNKNOWN' END,reversal_outcome=CASE WHEN transaction_type='REVERSAL' THEN 'UNKNOWN' ELSE NULL END,send_started_at=?,response_deadline_at=? WHERE id=?",Timestamp.from(started),Timestamp.from(started.plusMillis(timeout)),id);
        db.update("INSERT INTO send_attempts(execution_id) VALUES (?)",id);
    }
    public List<Map<String,Object>> correlation(UUID version,String key){return key==null?List.of():db.queryForList("""
        SELECT * FROM transaction_executions WHERE environment='MOCK' AND connection_version_id=?
        AND correlation_data->'verification'->>'key'=? FOR UPDATE
        """,version,key);}
    public List<Map<String,Object>> sending(UUID version){return db.queryForList("SELECT id FROM transaction_executions WHERE connection_version_id=? AND delivery_status IN ('SENDING','WAITING_RESPONSE') FOR UPDATE",version);}
    public List<Map<String,Object>> nextRetail(){return db.queryForList("""
        SELECT e.*,cv.settings FROM transaction_executions e JOIN connection_versions cv ON cv.id=e.connection_version_id
        WHERE e.environment='MOCK' AND e.delivery_status='ACCEPTED' AND e.send_started_at IS NULL
        AND NOT EXISTS(SELECT 1 FROM execution_dispatch_claims c WHERE c.execution_id=e.id)
        AND NOT EXISTS(SELECT 1 FROM send_attempts a WHERE a.execution_id=e.id)
        ORDER BY e.accepted_at LIMIT 1 FOR UPDATE OF e SKIP LOCKED
        """);}
    public boolean available(Map<String,Object> execution){
        // Reversal khắc phục dùng snapshot gốc; khóa terminal không hủy quyền xử lý khắc phục.
        if("REVERSAL".equals(execution.get("transaction_type")))return true;
        // Không khóa phía nullable của LEFT JOIN; khóa hồ sơ riêng trước khi kiểm tra terminal.
        boolean profile=execution.get("source_profile_id")==null||!db.queryForList("SELECT id FROM test_profiles WHERE id=? AND active FOR SHARE",execution.get("source_profile_id")).isEmpty();
        var terminals=db.queryForList("""
            SELECT t.id FROM terminals t LEFT JOIN merchants m ON m.id=t.merchant_id
            LEFT JOIN test_profiles p ON p.id=? JOIN connection_versions cv ON cv.id=?
            JOIN connection_profiles cp ON cp.id=cv.profile_id
            WHERE t.id=? AND t.active AND (t.terminal_type='ATM' OR m.active) AND (p.active OR p.id IS NULL) AND cp.active FOR SHARE OF t,cp
            """,execution.get("source_profile_id"),execution.get("connection_version_id"),execution.get("terminal_id"));
        boolean merchant=!"POS".equals(execution.get("terminal_type"))||!db.queryForList("""
            SELECT m.id FROM merchants m JOIN terminals t ON t.merchant_id=m.id WHERE t.id=? AND m.active FOR SHARE OF m
            """,execution.get("terminal_id")).isEmpty();
        return profile&&merchant&&!terminals.isEmpty();
    }
    public void notSent(UUID id){db.update("UPDATE transaction_executions SET delivery_status='FAILED_NOT_SENT' WHERE id=?",id);}
    public OptionalLong nextStan(Object acquirer,Instant instant){
        var rows=db.queryForList("""
            INSERT INTO napas_stan_counters(acquirer,utc_day,last_value) VALUES (?,?,1)
            ON CONFLICT(acquirer,utc_day) DO UPDATE SET last_value=napas_stan_counters.last_value+1
            WHERE napas_stan_counters.last_value<999999 RETURNING last_value
            """,acquirer,java.sql.Date.valueOf(instant.atZone(java.time.ZoneOffset.UTC).toLocalDate()));
        return rows.isEmpty()?OptionalLong.empty():OptionalLong.of(((Number)rows.getFirst().get("last_value")).longValue());
    }
    public long nextLabReference(){return db.queryForObject("SELECT nextval('lab_retail_reference_seq')",Long.class);}
    public void saveCorrelation(UUID id,String encoded){db.update("UPDATE transaction_executions SET correlation_data=?::jsonb WHERE id=?",encoded,id);}
    public void review(UUID id){db.update("UPDATE transaction_executions SET review_status='REQUIRED' WHERE id=?",id);}
    // Trigger tăng revision khi timeline có evidence mới, không áp lại kết quả nghiệp vụ.
    public void responseEvidenceObserved(UUID id){db.update("UPDATE transaction_executions SET review_status=review_status WHERE id=?",id);}
    public void applyResponse(UUID id,Map<String,Object> response,Instant received,boolean late){
        db.update("""
            UPDATE transaction_executions SET delivery_status='RESPONSE_RECEIVED',business_outcome=?,reversal_outcome=?,
            response_code=?,response_received_at=?,response_processed_at=clock_timestamp(),
            timed_out_at=CASE WHEN ? THEN coalesce(timed_out_at,response_deadline_at) ELSE timed_out_at END,
            late_response_received_at=CASE WHEN ? THEN ? ELSE late_response_received_at END,
            review_status=CASE WHEN ? THEN 'REQUIRED' ELSE review_status END WHERE id=?
            """,response.get("businessOutcome"),response.get("reversalOutcome"),response.get("responseCode"),Timestamp.from(received),late,late,Timestamp.from(received),late||"UNKNOWN".equals(response.get("businessOutcome"))||"UNKNOWN".equals(response.get("reversalOutcome")),id);
    }
    public void writeCompleted(UUID id){db.update("UPDATE send_attempts SET result='WRITE_COMPLETED',finished_at=now() WHERE execution_id=?",id);}
    public void waiting(UUID id){db.update("UPDATE transaction_executions SET delivery_status='WAITING_RESPONSE' WHERE id=?",id);}
    public void fail(UUID id,String status,boolean notSent,String code){
        db.update("""
            UPDATE transaction_executions SET delivery_status=?,business_outcome=CASE WHEN transaction_type='REVERSAL' THEN NULL ELSE ? END,
            reversal_outcome=CASE WHEN transaction_type='REVERSAL' THEN ? ELSE NULL END,review_status=?,
            timed_out_at=CASE WHEN ?='TIMED_OUT' THEN clock_timestamp() ELSE timed_out_at END
            WHERE id=? AND delivery_status IN ('ACCEPTED','SENDING','WAITING_RESPONSE')
            """,status,notSent?"NOT_EVALUATED":"UNKNOWN",notSent?"NOT_EVALUATED":"UNKNOWN",notSent?"NONE":"REQUIRED",status,id);
        db.update("""
            UPDATE send_attempts SET result=CASE WHEN result='WRITE_COMPLETED' THEN result ELSE ? END,
            finished_at=now(),error_code=? WHERE execution_id=?
            """,notSent?"FAILED_NOT_SENT":"SENT_UNKNOWN",code,id);
    }
    public List<Map<String,Object>> expiredRetail(Instant now){return db.queryForList("""
        SELECT id FROM transaction_executions WHERE environment='MOCK'
        AND delivery_status IN ('SENDING','WAITING_RESPONSE','SENT_UNKNOWN') AND response_deadline_at<=? FOR UPDATE SKIP LOCKED
        """,Timestamp.from(now));}
    public void timedOut(UUID id){db.update("UPDATE transaction_executions SET delivery_status='TIMED_OUT',timed_out_at=response_deadline_at WHERE id=?",id);}
}
