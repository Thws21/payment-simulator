package vn.acq.simulator.transaction;

import vn.acq.simulator.common.exception.ApiException;

import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class ExecutionService {
    private final ExecutionRepository repository;
    private final ExecutionJournal journal;
    private final ExecutionSnapshotBuilder snapshots;
    private final TransactionTemplate tx;
    private final IdempotencyService keys;
    private final vn.acq.simulator.auth.CurrentUserService users;
    private final vn.acq.simulator.transaction.port.CardInputResolver cardInputs;
    private final List<vn.acq.simulator.transaction.port.SubmissionValidator> validators;
    private final vn.acq.simulator.transaction.port.ReversalRules reversalRules;
    private final vn.acq.simulator.security.AccessPolicy access;
    private final com.fasterxml.jackson.databind.ObjectReader exactNumbers;
    public ExecutionService(ExecutionRepository repository, ExecutionJournal journal, ExecutionSnapshotBuilder snapshots, TransactionTemplate tx, IdempotencyService keys, List<vn.acq.simulator.transaction.port.SubmissionValidator> validators, vn.acq.simulator.auth.CurrentUserService users, vn.acq.simulator.transaction.port.CardInputResolver cardInputs, vn.acq.simulator.transaction.port.ReversalRules reversalRules, vn.acq.simulator.security.AccessPolicy access,com.fasterxml.jackson.databind.ObjectMapper json) {
        this.repository=repository; this.journal=journal; this.snapshots=snapshots; this.tx=tx; this.keys=keys; this.validators=List.copyOf(validators); this.users=users;this.cardInputs=cardInputs;
        this.reversalRules=reversalRules;this.access=access;
        exactNumbers=json.reader().with(com.fasterxml.jackson.databind.DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    }
    public record Create(String environment, String transactionType, UUID sourceProfileId, UUID terminalId,
                         String amountMinor, String currency, String sourceInputMethod, String note, UUID cardInputId,String mockScenario) {
        public Create(String environment,String transactionType,UUID sourceProfileId,UUID terminalId,
                      String amountMinor,String currency,String sourceInputMethod,String note,UUID cardInputId){
            this(environment,transactionType,sourceProfileId,terminalId,amountMinor,currency,sourceInputMethod,note,cardInputId,null);
        }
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
            .orElseThrow(()->new ApiException(422,"SLICE_NOT_SUPPORTED","Nghiệp vụ hoặc môi trường chưa được hỗ trợ"))
            .canonical(request);
    }
    public Submission create(UUID user, String rawKey, Create request) {
        String key=keys.key(rawKey);
        TreeMap<String,Object> body=canonical(request);
        String hash=keys.hash(body);
        return tx.execute(s -> {
            // Khóa theo người dùng + khóa chống trùng; tránh hai request cùng tạo execution.
            repository.lockSubmission(user,key);
            var existing=repository.submission(user,key);
            if(!existing.isEmpty()){
                if(!hash.equals(existing.getFirst().get("request_hash")))
                    throw new ApiException(409,"IDEMPOTENCY_CONFLICT","Cùng khóa nhưng khác dữ liệu yêu cầu");
                return new Submission(false,(UUID)existing.getFirst().get("id"));
            }
            if(repository.closed(user,key))
                throw new ApiException(409,"SUBMISSION_CLOSED","Khóa yêu cầu đã khép; không thể tạo execution bằng khóa này");
            if(!"RETAIL".equals(request.transactionType()))return createBusiness(user,key,hash,request,body);
            // Kiểm tra danh mục sau khi tìm lần cũ: vô hiệu hóa POS không làm mất khả năng phục hồi.
            vn.acq.simulator.transaction.port.CardInputResolver.Source prepared = request.cardInputId()==null?null:
                cardInputs.resolve(user,request.cardInputId(),request.terminalId(),request.transactionType());
            UUID profileId=prepared==null?request.sourceProfileId():prepared.profileId();
            var profiles=repository.activeProfiles(profileId);
            var terminals=repository.activeRetailTerminals(request.terminalId());
            if((profileId!=null && profiles.isEmpty()) || terminals.isEmpty())
                throw new ApiException(422,"MASTER_DATA_UNAVAILABLE","Hồ sơ hoặc merchant/POS không khả dụng");
            var bindings=repository.activeRetailBindings();
            if(bindings.isEmpty()) throw new ApiException(422,"CONFIGURATION_MISSING","Chưa có cấu hình MOCK Retail hoạt động");
            var terminal=terminals.getFirst();var binding=bindings.getFirst();
            var settings=(Map<?,?>)decode(binding.get("settings"));
            if(!Set.of("ISO8583_TCP_LAB","NAPAS_RETAIL_V1","ACQ_ISO8583_LAB_V1","SOURCE_RETAIL_DEMONSTRATION_V1","SOURCE_RETAIL_EXTERNAL_V1").contains(Objects.toString(settings.get("connector"),"")))
                throw new ApiException(422,"TCP_CONNECTOR_REQUIRED","Chỉ hỗ trợ kết nối TCP cho giao dịch mới");
            boolean napas=Set.of("NAPAS_RETAIL_V1","ACQ_ISO8583_LAB_V1").contains(settings.get("connector"));
            if(!napas&&!RetailHandler.source(settings)
                    &&(prepared==null||!"MAGSTRIPE_FIXTURE".equals(prepared.snapshot().get("captureMode"))||!"NO_PIN".equals(prepared.snapshot().get("pinMode"))))
                throw new ApiException(422,"NAPAS_CARD_SOURCE_REQUIRED","Giao dịch TCP cần nguồn thẻ từ fixture NO_PIN");
            if(RetailHandler.source(settings)){
                if(prepared==null||!"MAGSTRIPE_FIXTURE".equals(prepared.snapshot().get("captureMode"))||!"NO_PIN".equals(prepared.snapshot().get("pinMode")))
                    throw new ApiException(422,"SOURCE_RETAIL_CARD_REQUIRED","Retail source demo cần nguồn thẻ từ fixture đã chuẩn bị");
                if(!terminal.get("communication_code").toString().matches("[ -~]{8}")||!terminal.get("merchant_communication_code").toString().matches("[ -~]{15}"))
                    throw new ApiException(422,"SOURCE_RETAIL_TERMINAL_CONFIGURATION","TID/MID không đúng envelope nguồn");
                var defaults=(Map<?,?>)decode(terminal.get("defaults"));
                if(!"VND".equals(defaults.get("currency"))||!zeroExponent(terminal.get("defaults")))
                    throw new ApiException(422,"SOURCE_RETAIL_CURRENCY_CONFIGURATION","Currency/exponent terminal chưa hỗ trợ");
            }
            if(napas&&request.mockScenario()!=null)throw new ApiException(400,"SCENARIO_CONTROL_AT_SIMULATOR","Kịch bản TCP cấu hình tại Go");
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
            var snapshot=snapshots.retail(request,prepared,profiles.isEmpty()?Map.of():profiles.getFirst(),terminal,binding,settings);
            UUID id=UUID.randomUUID();
            repository.insertRetail(id,user,key,hash,profileId,request,binding,encode(snapshot),body.get("note"));
            event(id,"ACCEPTED",Map.of("environment","MOCK"));
            return new Submission(true,id);
        });
    }
    private boolean zeroExponent(Object defaults){
        try{
            // Đọc numeric gốc bằng decimal chính xác, tránh cả truncation/overflow và underflow double.
            var exponent=exactNumbers.readTree(defaults.toString()).path("minorUnits");
            return exponent.isNumber()&&exponent.decimalValue().signum()==0;
        }catch(com.fasterxml.jackson.core.JsonProcessingException invalid){return false;}
    }
    private Submission createBusiness(UUID user,String key,String hash,Create request,Map<String,Object> body){
        var prepared=request.cardInputId()==null?null:cardInputs.resolve(user,request.cardInputId(),request.terminalId(),request.transactionType());
        var profiles=repository.activeProfiles(prepared==null?request.sourceProfileId():prepared.profileId());
        var terminals=repository.activeBusinessTerminals(request.terminalId(),request.transactionType());
        if(profiles.isEmpty()||terminals.isEmpty())throw new ApiException(422,"MASTER_DATA_UNAVAILABLE","Nguồn thử hoặc terminal không hỗ trợ nghiệp vụ");
        var bindings=repository.activeBindings(request.transactionType());
        if(bindings.isEmpty())throw new ApiException(422,"CONFIGURATION_MISSING","Chưa có cấu hình nghiệp vụ hoạt động");
        var binding=bindings.getFirst();var settings=(Map<?,?>)decode(binding.get("settings"));
        boolean tcp="ACQ_ISO8583_LAB_V1".equals(settings.get("connector"));
        if(!tcp)throw new ApiException(422,"TCP_CONNECTOR_REQUIRED","Nghiệp vụ cần profile TCP tương thích");
        if(tcp){
            if(!Boolean.FALSE.equals(settings.get("requiresPin"))||!Boolean.FALSE.equals(settings.get("requiresMac")))throw new ApiException(422,"SECURITY_PROVIDER_REQUIRED","Profile yêu cầu PIN/MAC chưa triển khai");
            if(request.mockScenario()!=null)throw new ApiException(400,"SCENARIO_CONTROL_AT_SIMULATOR","Kịch bản TCP cấu hình tại Go");
            if(prepared==null||!"MAGSTRIPE_FIXTURE".equals(prepared.snapshot().get("captureMode"))||!"NO_PIN".equals(prepared.snapshot().get("pinMode")))throw new ApiException(422,"NAPAS_CARD_SOURCE_REQUIRED","Cần thẻ từ fixture NO_PIN");
            var terminal=terminals.getFirst();
            if(!terminal.get("communication_code").toString().matches("[ -~]{8}")||!Objects.toString(terminal.get("merchant_communication_code")==null?terminal.get("acceptor_communication_code"):terminal.get("merchant_communication_code"),"").matches("[ -~]{15}"))throw new ApiException(422,"NAPAS_TERMINAL_CONFIGURATION","Cần TID 8 và acceptor 15 byte");
        }
        var snapshot=snapshots.business(request,profiles.getFirst(),terminals.getFirst(),binding,settings);
        if(tcp){snapshot.put("source",prepared.snapshot());snapshot.remove("simulation");}
        UUID id=UUID.randomUUID();repository.insertBusiness(id,user,key,hash,request,(UUID)profiles.getFirst().get("id"),terminals.getFirst(),binding,encode(snapshot),body.get("note"));
        journal.event(id,"ACCEPTED",Map.of("environment","MOCK","transactionType",request.transactionType()));
        return new Submission(true,id);
    }
    public record Reversal(String reversalReason,String mockScenario){}
    public Submission reverse(UUID user,String rawKey,UUID originalId,Reversal request){
        if(request==null||request.reversalReason()==null)throw new ApiException(400,"INVALID_REVERSAL_REASON","Thiếu lý do Reversal");
        if(request.mockScenario()!=null)throw new ApiException(400,"SCENARIO_CONTROL_AT_SIMULATOR","Kịch bản cấu hình tại TCP simulator");
        String key=keys.key(rawKey);
        var body=new TreeMap<String,Object>();body.put("originalExecutionId",originalId.toString());body.put("reversalReason",request.reversalReason());body.put("mockScenario","APPROVED");
        String hash=keys.hash(body);
        return tx.execute(status->{
            repository.lockSubmission(user,key);
            var existing=repository.submission(user,key);
            if(!existing.isEmpty()){
                if(!hash.equals(existing.getFirst().get("request_hash")))throw new ApiException(409,"IDEMPOTENCY_CONFLICT","Cùng khóa nhưng khác yêu cầu");
                return new Submission(false,(UUID)existing.getFirst().get("id"));
            }
            if(repository.closed(user,key))throw new ApiException(409,"SUBMISSION_CLOSED","Khóa yêu cầu đã khép");
            // Khóa cùng hàng gốc với thao tác trả tiền, chống đảo đồng thời kể cả dùng khóa khác.
            var original=repository.lockOwned(originalId,user);
            var binding=repository.reversalBinding((UUID)original.get("connection_version_id"),true);
            var rules=binding.isEmpty()?Map.<String,Object>of():object(binding.get("rules"));
            if("ACQ_ISO8583_LAB_V1".equals(rules.get("connector"))&&request.mockScenario()!=null)throw new ApiException(400,"SCENARIO_CONTROL_AT_SIMULATOR","Kịch bản TCP cấu hình tại Go");
            var eligibility=reversalRules.eligibility(original,rules,repository.reversalId(originalId)!=null);
            if(!Boolean.TRUE.equals(eligibility.get("allowed")))throw new ApiException(409,eligibility.get("reasonCode").toString(),eligibility.get("reason").toString());
            String reason=reversalRules.reason(original,request.reversalReason());
            var snapshot=snapshots.reversal(original,object(original.get("request_snapshot")),binding,rules);
            UUID id=UUID.randomUUID();repository.insertReversal(id,user,key,hash,original,reason,binding,encode(snapshot));
            journal.event(id,"ACCEPTED",Map.of("originalExecutionId",originalId,"automatic",false));
            journal.event(originalId,"REVERSAL_REQUESTED",Map.of("reversalExecutionId",id,"reason",reason,"actorId",user));
            return new Submission(true,id);
        });
    }
    public Map<String,Object> recordCash(UUID user,UUID id,String outcome){
        if(outcome==null||!Set.of("FULL_DISPENSED","NOT_DISPENSED").contains(outcome))throw new ApiException(400,"INVALID_CASH_OUTCOME","Chọn kết quả trả tiền hợp lệ");
        return tx.execute(status->{
            var row=repository.lockOwned(id,user);
            if(!"CASH".equals(row.get("transaction_type")))throw new ApiException(422,"NOT_CASH","Giao dịch không phải Cash");
            if(!"NOT_ATTEMPTED".equals(row.get("cash_outcome"))){
                if(!outcome.equals(row.get("cash_outcome")))throw new ApiException(409,"CASH_OUTCOME_CONFLICT","Kết quả trả tiền đã ghi không được thay đổi");
                return detail(id,user,false);
            }
            if(!cashAllowed(row))throw new ApiException(409,"CASH_OUTCOME_BLOCKED","Chỉ trả tiền khi approved đúng hạn, không review hoặc Reversal");
            repository.cashOutcome(id,outcome);
            journal.event(id,"CASH_OUTCOME_RECORDED",Map.of("cashOutcome",outcome,"actorId",user));
            return detail(id,user,false);
        });
    }
    private boolean cashAllowed(Map<String,Object> row){
        return "CASH".equals(row.get("transaction_type"))&&"NOT_ATTEMPTED".equals(row.get("cash_outcome"))
            &&"APPROVED".equals(row.get("business_outcome"))&&"RESPONSE_RECEIVED".equals(row.get("delivery_status"))
            &&"NONE".equals(row.get("review_status"))&&row.get("timed_out_at")==null&&row.get("late_response_received_at")==null
            &&row.get("response_received_at")!=null&&row.get("response_deadline_at")!=null
            &&!((java.sql.Timestamp)row.get("response_received_at")).after((java.sql.Timestamp)row.get("response_deadline_at"))
            &&repository.reversalId((UUID)row.get("id"))==null;
    }
    @SuppressWarnings("unchecked") private Map<String,Object> object(Object value){return (Map<String,Object>)decode(value);}
    public Map<String,Object> closeSubmission(UUID user,String rawKey) {
        String key=keys.key(rawKey);
        return tx.execute(s->{
            // Dùng cùng khóa transaction với create: yêu cầu tạo và khép không thể vượt nhau.
            repository.lockSubmission(user,key);
            var existing=repository.submission(user,key);
            if(!existing.isEmpty())
                return Map.<String,Object>of("status","EXECUTION_EXISTS","executionId",existing.getFirst().get("id"));
            if(repository.close(user,key)) journal.closedSubmission(user,key);
            return Map.<String,Object>of("status","CLOSED_WITHOUT_EXECUTION");
        });
    }
    public UUID resolve(UUID user,String key) {
        var rows=repository.submission(user,keys.key(key));
        if(rows.isEmpty()){
            if(repository.closed(user,keys.key(key)))
                throw new ApiException(410,"SUBMISSION_CLOSED","Backend đã khép khóa yêu cầu và chặn tạo execution bằng khóa này");
            throw new ApiException(404,"SUBMISSION_NOT_FOUND_YET","Chưa tìm thấy tại thời điểm tra cứu; không kết luận yêu cầu chưa được tiếp nhận");
        }
        return (UUID)rows.getFirst().get("id");
    }
    public Map<String,Object> owned(UUID id,UUID user,boolean admin) {
        var rows=repository.owned(id,user,admin&&access.canReadAll(user));
        if(rows.isEmpty()) throw new ApiException(404,"EXECUTION_NOT_FOUND","Không tìm thấy giao dịch");
        access.authorize(user,rows.getFirst(),vn.acq.simulator.security.AccessPolicy.Action.READ);
        return rows.getFirst();
    }
    public Map<String,Object> response(Map<String,Object> row) {return response(row,(UUID)row.get("requested_by"));}
    public Map<String,Object> response(Map<String,Object> row,UUID user) {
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
        var binding=repository.reversalBinding((UUID)row.get("connection_version_id"),false);
        var policy=binding.isEmpty()?Map.<String,Object>of():object(binding.get("rules"));
        boolean owner=user.equals(row.get("requested_by"));
        out.put("actions",Map.of("recordCashOutcome",Map.of("allowed",owner&&cashAllowed(row),"reasonCode","CASH".equals(row.get("transaction_type"))?"CASH_STATE_CHECK":"NOT_APPLICABLE","reason","Chỉ chủ giao dịch ghi kết quả Cash approved đúng hạn, chưa review/đảo"),
            "requestReversal",owner?reversalRules.eligibility(row,policy,repository.reversalId((UUID)row.get("id"))!=null):Map.of("allowed",false,"eligibility","BLOCKED","reasonCode","NOT_OWNER","reason","Chỉ chủ giao dịch được yêu cầu Reversal")));
        return out;
    }
    public Map<String,Object> detail(UUID id, UUID user,boolean admin) {
        var row=owned(id,user,admin);var out=response(row,user);
        out.put("requestSnapshot",decode(row.get("request_snapshot")));
        out.put("originalExecutionId",row.get("original_execution_id"));out.put("reversalExecutionId",repository.reversalId(id));
        out.put("balanceObservations",repository.balances(id));
        out.put("balanceDataStatus",repository.balanceDataStatus(id));
        out.put("timeline",journal.timeline(id));
        return out;
    }
    public Map<String,Object> history(UUID user, boolean admin,String environment,String type,int page,int size){
        return history(user,admin,environment,type,null,page,size);
    }
    public Map<String,Object> history(UUID user, boolean admin,String environment,String type,String terminalType,int page,int size){
        // Claim JWT có thể còn ADMIN sau khi hạ quyền; quyền hiện hành lấy từ DB.
        admin=access.canReadAll(user)&&admin;
        if((terminalType!=null && !Set.of("POS","ATM").contains(terminalType)) || page<0 || size<1 || size>100 || (environment!=null && !Set.of("MOCK","WAY4").contains(environment))
            || (type!=null && !Set.of("RETAIL","CASH","BALANCE_INQUIRY","REVERSAL").contains(type)))
            throw new ApiException(400,"INVALID_FILTER","Bộ lọc hoặc phân trang không hợp lệ");
        long count=repository.count(user,admin,environment,type,terminalType);
        var rows=repository.history(user,admin,environment,type,terminalType,page,size);
        var content=rows.stream().map(r->{
            var out=response(r,user);out.put("amountMinor",r.get("amount_minor")==null?null:r.get("amount_minor").toString());
            out.put("currency",r.get("currency"));out.put("displayStatusLabel",Objects.toString(r.get("reversal_outcome"),Objects.toString(r.get("business_outcome")))+" / "+r.get("delivery_status"));
            out.put("reversalDisplayStatusLabel",r.get("reversal_outcome"));return out;
        }).toList();
        return Map.of("content",content,"totalElements",count,"totalPages",(count+size-1)/size);
    }
    public void event(UUID id,String type,Map<String,Object> details){journal.event(id,type,details);}
    public String encode(Object value){return journal.encode(value);}
    public Object decode(Object value){return journal.decode(value);}
    private String time(Object value){return value==null?null:((java.sql.Timestamp)value).toInstant().toString();}
}
