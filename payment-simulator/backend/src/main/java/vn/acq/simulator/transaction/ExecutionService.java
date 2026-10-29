package vn.acq.simulator.transaction;

import vn.acq.simulator.common.exception.ApiException;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class ExecutionService {
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final ObjectMapper json;
    private final IdempotencyService keys;
    private final vn.acq.simulator.auth.CurrentUserService users;
    private final vn.acq.simulator.transaction.port.CardInputResolver cardInputs;
    private final List<vn.acq.simulator.transaction.port.SubmissionValidator> validators;
    public ExecutionService(JdbcTemplate db, TransactionTemplate tx, ObjectMapper json, IdempotencyService keys, List<vn.acq.simulator.transaction.port.SubmissionValidator> validators, vn.acq.simulator.auth.CurrentUserService users, vn.acq.simulator.transaction.port.CardInputResolver cardInputs) {
        this.db=db; this.tx=tx; this.json=json; this.keys=keys; this.validators=List.copyOf(validators); this.users=users;this.cardInputs=cardInputs;
    }
    public record Create(String environment, String transactionType, UUID sourceProfileId, UUID terminalId,
                         String amountMinor, String currency, String sourceInputMethod, String note, UUID cardInputId) {
        // Giữ constructor cũ cho các bài kiểm thử và client của slice trước.
        public Create(String environment,String transactionType,UUID sourceProfileId,UUID terminalId,
                      String amountMinor,String currency,String sourceInputMethod,String note){
            this(environment,transactionType,sourceProfileId,terminalId,amountMinor,currency,sourceInputMethod,note,null);
        }
    }
    public record Submission(boolean created, UUID id) {}

    public UUID activeUser(String subject) {
        return users.requireActive(subject);
    }
    private TreeMap<String,Object> canonical(Create request) {
        if(request.environment()==null || request.transactionType()==null || request.terminalId()==null)
            throw new ApiException(400,"INVALID_REQUEST","Thiếu dữ liệu bắt buộc");
        return validators.stream().filter(validator->validator.supports(request)).findFirst()
            .orElseThrow(()->new ApiException(422,"SLICE_NOT_SUPPORTED","Hiện chỉ hỗ trợ Retail qua MOCK"))
            .canonical(request);
    }
    public Submission create(UUID user, String rawKey, Create request) {
        String key=keys.key(rawKey);
        TreeMap<String,Object> body=canonical(request);
        String hash=keys.hash(body);
        return tx.execute(s -> {
            // Khóa theo người dùng + khóa chống trùng; tránh hai request cùng tạo execution.
            db.queryForObject("SELECT pg_advisory_xact_lock(hashtextextended(?,0))",Object.class,user+":"+key);
            var existing=db.queryForList("SELECT id,request_hash FROM transaction_executions WHERE requested_by=? AND idempotency_key=?",user,key);
            if(!existing.isEmpty()){
                if(!hash.equals(existing.getFirst().get("request_hash")))
                    throw new ApiException(409,"IDEMPOTENCY_CONFLICT","Cùng khóa nhưng khác dữ liệu yêu cầu");
                return new Submission(false,(UUID)existing.getFirst().get("id"));
            }
            if(Boolean.TRUE.equals(db.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM closed_submission_keys WHERE requested_by=? AND idempotency_key=?)
                """,Boolean.class,user,key)))
                throw new ApiException(409,"SUBMISSION_CLOSED","Khóa yêu cầu đã khép; không thể tạo execution bằng khóa này");
            // Kiểm tra danh mục sau khi tìm lần cũ: vô hiệu hóa POS không làm mất khả năng phục hồi.
            vn.acq.simulator.transaction.port.CardInputResolver.Source prepared = request.cardInputId()==null?null:
                cardInputs.resolve(user,request.cardInputId(),request.terminalId());
            UUID profileId=prepared==null?request.sourceProfileId():prepared.profileId();
            var profiles=profileId==null?List.<Map<String,Object>>of():db.queryForList(
                "SELECT * FROM test_profiles WHERE id=? AND environment='MOCK' AND active FOR SHARE",profileId);
            var terminals=db.queryForList("""
                SELECT t.*,m.code AS merchant_code,m.name AS merchant_name,m.communication_code AS merchant_communication_code
                FROM terminals t JOIN merchants m ON m.id=t.merchant_id
                WHERE t.id=? AND t.environment='MOCK' AND t.terminal_type='POS' AND t.active AND m.active
                FOR SHARE OF t,m
                """,request.terminalId());
            if((profileId!=null && profiles.isEmpty()) || terminals.isEmpty())
                throw new ApiException(422,"MASTER_DATA_UNAVAILABLE","Hồ sơ hoặc merchant/POS không khả dụng");
            var bindings=db.queryForList("""
                SELECT b.*,cv.settings FROM active_configuration_bindings b
                JOIN connection_versions cv ON cv.id=b.connection_version_id
                JOIN connection_profiles cp ON cp.id=cv.profile_id
                WHERE b.environment='MOCK' AND b.transaction_type='RETAIL' AND cp.active FOR SHARE OF b,cp
                """);
            if(bindings.isEmpty()) throw new ApiException(422,"CONFIGURATION_MISSING","Chưa có cấu hình MOCK Retail hoạt động");
            var terminal=terminals.getFirst();var binding=bindings.getFirst();
            var settings=(Map<?,?>)decode(binding.get("settings"));
            boolean napas="NAPAS_RETAIL_V1".equals(settings.get("connector"));
            if(napas){
                if(!Boolean.FALSE.equals(settings.get("requiresPin"))||!Boolean.FALSE.equals(settings.get("requiresMac")))
                    throw new ApiException(422,"SECURITY_PROVIDER_REQUIRED","Profile yêu cầu provider PIN/MAC chưa triển khai");
                if(prepared==null||!"MAGSTRIPE_FIXTURE".equals(prepared.snapshot().get("captureMode"))||!"NO_PIN".equals(prepared.snapshot().get("pinMode")))
                    throw new ApiException(422,"NAPAS_CARD_SOURCE_REQUIRED","Profile NAPAS Retail v1 cần nguồn thẻ từ fixture, NO_PIN");
                if(!terminal.get("communication_code").toString().matches("[ -~]{8}")||!terminal.get("merchant_communication_code").toString().matches("[ -~]{15}"))
                    throw new ApiException(422,"NAPAS_TERMINAL_CONFIGURATION","POS/Merchant chưa có TID 8 byte và MID 15 byte cho profile này");
            }
            if(("ISO8583_TCP_LAB".equals(settings.get("connector"))||napas) && Long.parseLong(request.amountMinor())>9_999_999_999L)
                throw new ApiException(422,"TCP_LAB_AMOUNT_RANGE","Bài thử TCP hỗ trợ tối đa 9.999.999.999 VND");
            var snapshot=new LinkedHashMap<String,Object>();
            snapshot.put("schemaVersion",1);
            if(prepared!=null) snapshot.put("source",prepared.snapshot());
            else {
                var profile=profiles.getFirst();
                snapshot.put("source",Map.of("profileCode",profile.get("code"),"displayName",profile.get("display_name"),
                    "maskedIdentifier",profile.get("masked_identifier")));
            }
            snapshot.put("terminal",Map.of("code",terminal.get("code"),"name",terminal.get("name"),
                "communicationCode",terminal.get("communication_code"),"type","POS"));
            snapshot.put("merchant",Map.of("code",terminal.get("merchant_code"),"name",terminal.get("merchant_name"),"communicationCode",terminal.get("merchant_communication_code")));
            snapshot.put("amount",Map.of("minor",request.amountMinor(),"currency","VND","minorUnits",0));
            snapshot.put("configuration",Map.of("connectionVersionId",binding.get("connection_version_id"),
                "templateVersionId",binding.get("message_template_version_id"),"connector",settings.get("connector")));
            UUID id=UUID.randomUUID();
            db.update("""
                INSERT INTO transaction_executions(id,environment,transaction_type,requested_by,idempotency_key,
                request_hash,source_profile_id,terminal_id,terminal_type,connection_version_id,
                message_template_version_id,amount_minor,currency,request_snapshot,note,business_outcome,card_input_id)
                VALUES (?,'MOCK','RETAIL',?,?,?,?,?,'POS',?,?,?,'VND',?::jsonb,?,'NOT_EVALUATED',?)
                """,id,user,key,hash,profileId,request.terminalId(),binding.get("connection_version_id"),
                binding.get("message_template_version_id"),Long.parseLong(request.amountMinor()),encode(snapshot),body.get("note"),request.cardInputId());
            event(id,"ACCEPTED",Map.of("environment","MOCK"));
            return new Submission(true,id);
        });
    }
    public Map<String,Object> closeSubmission(UUID user,String rawKey) {
        String key=keys.key(rawKey);
        return tx.execute(s->{
            // Dùng cùng khóa transaction với create: yêu cầu tạo và khép không thể vượt nhau.
            db.queryForObject("SELECT pg_advisory_xact_lock(hashtextextended(?,0))",Object.class,user+":"+key);
            var existing=db.queryForList("SELECT id FROM transaction_executions WHERE requested_by=? AND idempotency_key=?",user,key);
            if(!existing.isEmpty())
                return Map.<String,Object>of("status","EXECUTION_EXISTS","executionId",existing.getFirst().get("id"));
            int inserted=db.update("""
                INSERT INTO closed_submission_keys(requested_by,idempotency_key) VALUES (?,?) ON CONFLICT DO NOTHING
                """,user,key);
            if(inserted>0)db.update("""
                INSERT INTO admin_audit_events(actor_id,entity_type,action,redacted_changes)
                VALUES (?,'submission','CLOSE_UNUSED_KEY',?::jsonb)
                """,user,encode(Map.of("idempotencyKey",key)));
            return Map.<String,Object>of("status","CLOSED_WITHOUT_EXECUTION");
        });
    }
    public UUID resolve(UUID user,String key) {
        var rows=db.queryForList("SELECT id FROM transaction_executions WHERE requested_by=? AND idempotency_key=?",user,keys.key(key));
        if(rows.isEmpty()){
            if(Boolean.TRUE.equals(db.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM closed_submission_keys WHERE requested_by=? AND idempotency_key=?)
                """,Boolean.class,user,keys.key(key))))
                throw new ApiException(410,"SUBMISSION_CLOSED","Backend đã khép khóa yêu cầu và chặn tạo execution bằng khóa này");
            throw new ApiException(404,"SUBMISSION_NOT_FOUND_YET","Chưa tìm thấy tại thời điểm tra cứu; không kết luận yêu cầu chưa được tiếp nhận");
        }
        return (UUID)rows.getFirst().get("id");
    }
    public Map<String,Object> owned(UUID id,UUID user,boolean admin) {
        var rows=db.queryForList("SELECT * FROM transaction_executions WHERE id=? AND (requested_by=? OR ?)",id,user,admin);
        if(rows.isEmpty()) throw new ApiException(404,"EXECUTION_NOT_FOUND","Không tìm thấy giao dịch");
        return rows.getFirst();
    }
    public Map<String,Object> response(Map<String,Object> row) {
        Map<String,Object> out=new LinkedHashMap<>();
        for(String[] pair:new String[][]{{"id","executionId"},{"environment","environment"},{"transaction_type","transactionType"},
            {"delivery_status","deliveryStatus"},{"business_outcome","businessOutcome"},{"reversal_outcome","reversalOutcome"},
            {"cash_outcome","cashOutcome"},{"review_status","reviewStatus"},{"response_code","responseCode"},{"version","version"}})
            out.put(pair[1],row.get(pair[0]));
        out.put("acceptedAt",time(row.get("accepted_at")));
        for(String[] pair:new String[][]{{"send_started_at","sendStartedAt"},{"response_deadline_at","responseDeadlineAt"},
            {"timed_out_at","timedOutAt"},{"response_received_at","responseReceivedAt"},
            {"response_processed_at","responseProcessedAt"},{"late_response_received_at","lateResponseReceivedAt"}})
            out.put(pair[1],time(row.get(pair[0])));
        out.put("responseCodeDescription","MOCK_APPROVED".equals(row.get("response_code"))?"Mock chấp nhận giao dịch":null);
        out.put("actions",Map.of(
            "recordCashOutcome",Map.of("allowed",false,"reasonCode","NOT_APPLICABLE","reason","Retail không có thao tác trả tiền"),
            "requestReversal",Map.of("allowed",false,"eligibility","BLOCKED","reasonCode","SLICE_NOT_IMPLEMENTED","reason","Reversal chưa triển khai trong Slice 1")));
        return out;
    }
    public Map<String,Object> detail(UUID id, UUID user,boolean admin) {
        var row=owned(id,user,admin);var out=response(row);
        out.put("requestSnapshot",decode(row.get("request_snapshot")));
        out.put("originalExecutionId",row.get("original_execution_id"));out.put("reversalExecutionId",null);
        out.put("balanceObservations",List.of());
        out.put("timeline",db.queryForList("SELECT event_type,occurred_at,details FROM transaction_events WHERE execution_id=? ORDER BY id",id)
            .stream().map(e->Map.of("eventType",e.get("event_type"),"occurredAt",time(e.get("occurred_at")),"details",decode(e.get("details")))).toList());
        return out;
    }
    public Map<String,Object> history(UUID user, boolean admin,String environment,String type,int page,int size){
        if(page<0 || size<1 || size>100 || (environment!=null && !Set.of("MOCK","WAY4").contains(environment))
            || (type!=null && !Set.of("RETAIL","CASH","BALANCE_INQUIRY","REVERSAL").contains(type)))
            throw new ApiException(400,"INVALID_FILTER","Bộ lọc hoặc phân trang không hợp lệ");
        String where=" WHERE (requested_by=? OR ?) AND (?::text IS NULL OR environment=?) AND (?::text IS NULL OR transaction_type=?)";
        Object[] filters={user,admin,environment,environment,type,type};
        Long count=db.queryForObject("SELECT count(*) FROM transaction_executions"+where,Long.class,filters);
        var args=new ArrayList<>(Arrays.asList(filters));args.add(size);args.add((long)page*size);
        var rows=db.queryForList("SELECT * FROM transaction_executions"+where+" ORDER BY accepted_at DESC,id DESC LIMIT ? OFFSET ?",args.toArray());
        var content=rows.stream().map(r->{
            var out=response(r);out.put("amountMinor",r.get("amount_minor")==null?null:r.get("amount_minor").toString());
            out.put("currency",r.get("currency"));out.put("displayStatusLabel",r.get("business_outcome")+" / "+r.get("delivery_status"));
            out.put("reversalDisplayStatusLabel",null);return out;
        }).toList();
        return Map.of("content",content,"totalElements",count,"totalPages",(count+size-1)/size);
    }
    public void event(UUID id,String type,Map<String,Object> details){
        db.update("INSERT INTO transaction_events(execution_id,event_type,occurred_at,details) VALUES (?,?,now(),?::jsonb)",id,type,encode(details));
    }
    public String encode(Object value) {try{return json.writeValueAsString(value);}catch(Exception e){throw new IllegalStateException(e);}}
    public Object decode(Object value) {try{return json.readValue(value.toString(),Object.class);}catch(Exception e){throw new IllegalStateException(e);}}
    private String time(Object value){return value==null?null:((java.sql.Timestamp)value).toInstant().toString();}
}
