package vn.acq.simulator.cardinput;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import vn.acq.simulator.common.exception.ApiException;
import vn.acq.simulator.transaction.port.CardInputResolver;

@Service
public class CardInputService implements CardInputResolver, vn.acq.simulator.transaction.port.CardWireSource {
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final ObjectMapper json;
    private final CardPayloadCipher cipher;
    private final JsonNode catalog;

    public record Input(String environment,String transactionType,UUID terminalId,String captureMode,
                        UUID sourceProfileId,String pan,String expiryYymm,String pinMode) {
        // Tránh vô tình lộ dữ liệu khi DTO được đưa vào thông báo debug.
        @Override public String toString(){return "CardInput[REDACTED]";}
    }
    public CardInputService(JdbcTemplate db,TransactionTemplate tx,ObjectMapper json,CardPayloadCipher cipher) {
        this.db=db;this.tx=tx;this.json=json;this.cipher=cipher;
        try(var input=getClass().getResourceAsStream("/fixtures/payment-v1.json")) {
            catalog=json.readTree(input);
        } catch(Exception e){throw new IllegalStateException("Không đọc được catalog thẻ thử");}
    }
    private void context(String environment,String type,UUID terminal) {
        if(!"MOCK".equals(environment)||!Set.of("RETAIL","CASH","BALANCE_INQUIRY").contains(type))
            throw new ApiException(422,"CARD_INPUT_SCOPE_UNSUPPORTED","Hiện nguồn thẻ mới chỉ hỗ trợ Retail/MOCK");
        if(terminal==null)throw new ApiException(400,"INVALID_REQUEST","Thiếu Terminal POS");
        if(db.queryForList("""
            SELECT t.id FROM terminals t LEFT JOIN merchants m ON m.id=t.merchant_id AND m.environment=t.environment
            WHERE t.id=? AND t.environment='MOCK' AND t.active AND (t.terminal_type='ATM' OR m.active) AND (?<>'CASH' OR t.terminal_type='ATM') AND (?<>'RETAIL' OR t.terminal_type='POS')
            FOR SHARE OF t
            """,terminal,type,type).isEmpty())
            throw new ApiException(422,"MASTER_DATA_UNAVAILABLE","Merchant/POS không khả dụng");
    }
    public Map<String,Object> options(String environment,String type,UUID terminal) {
        return tx.execute(s->{
            context(environment,type,terminal);
            String profile=connector(type);
            boolean napas=Set.of("NAPAS_RETAIL_V1","ACQ_ISO8583_LAB_V1").contains(profile);
            boolean sourceDemo="SOURCE_RETAIL_DEMONSTRATION_V1".equals(profile),sourceExternal="SOURCE_RETAIL_EXTERNAL_V1".equals(profile);
            boolean fixtureOnly=true;
            List<Map<String,Object>> profiles=new ArrayList<>();
            for(JsonNode card:catalog.path("cards")) {
                var rows=db.queryForList("""
                    SELECT id,display_name,masked_identifier FROM test_profiles
                    WHERE id=? AND environment='MOCK' AND active AND credential_ref=?
                    """,UUID.fromString(card.path("sourceProfileId").asText()),card.path("credentialRef").asText());
                if(!rows.isEmpty()){
                    var row=rows.getFirst();
                    profiles.add(Map.of("id",row.get("id"),"displayName",row.get("display_name"),
                        "maskedIdentifier",maskedIdentifier(row.get("masked_identifier")),"captureModes",List.of("MAGSTRIPE_FIXTURE")));
                }
            }
            return Map.<String,Object>of("captureModes",List.of(
                choice("MANUAL_PAN","Nhập số thẻ bằng tay",!fixtureOnly,fixtureOnly?"Profile hiện tại chỉ hỗ trợ thẻ từ fixture":""),
                choice("MAGSTRIPE_FIXTURE","Mô phỏng quẹt thẻ từ",!profiles.isEmpty(),profiles.isEmpty()?"Chưa có hồ sơ thẻ từ hoạt động":""),
                choice("ICC_FIXTURE","Mô phỏng cắm thẻ chip",false,"Chưa có EMV fixture đã xác minh")),
                "pinModes",List.of(choice("NO_PIN","Không nhập PIN (TCP lab)",true,""),
                    choice("ONLINE_PIN","Online PIN",false,"Chưa cấu hình PIN block và khóa thử"),
                    choice("OFFLINE_PIN","Offline PIN",false,"Cần bộ xử lý chip và bằng chứng xác minh"),
                    choice("PIN_BYPASS","PIN bypass",false,"Chưa có policy cho phép bypass"),
                    choice("PIN_PAD_INOPERATIVE","PIN pad lỗi",false,"Chưa có policy xử lý lỗi PIN pad")),
                "profiles",profiles,"profile",profile,"scenarioControl",sourceDemo?"SOURCE_DEMONSTRATION_PEER":sourceExternal?"EXTERNAL_BLOCKED":"SIMULATOR_GO",
                "notice",sourceDemo?"Retail source demonstration: peer và chính sách thử riêng, chưa nghiệm thu NAPAS ngoài.":sourceExternal?"Kết nối ngoài đang bị chặn; metadata chưa chứng minh runtime sẵn sàng.":napas?"ISO lab: thẻ từ fixture, NO_PIN, không MAC; kịch bản cấu hình tại Simulator Go.":"Mô phỏng nguồn thẻ với NO_PIN; TCP lab cũ chưa đưa PAN/track vào frame ISO. Không xác minh PIN thật.");
        });
    }
    private Map<String,Object> choice(String code,String label,boolean allowed,String reason) {
        return Map.of("code",code,"label",label,"allowed",allowed,"reason",reason);
    }
    // Chỉ công bố tối đa bốn số cuối, kể cả khi dữ liệu danh mục bị nhập nhầm PAN rõ.
    public static String maskedIdentifier(Object value){
        String identifier=Objects.toString(value,"");
        var suffix=java.util.regex.Pattern.compile("([0-9]{4})$").matcher(identifier);
        return suffix.find()?"****"+suffix.group(1):"****";
    }
    private String connector(String type){
        var rows=db.queryForList("SELECT c.settings->>'connector' AS connector FROM active_configuration_bindings b JOIN connection_versions c ON c.id=b.connection_version_id WHERE b.environment='MOCK' AND b.transaction_type=?",type);
        if(rows.isEmpty())throw new ApiException(422,"CONFIGURATION_MISSING","Chưa có cấu hình TCP cho nghiệp vụ");
        String connector=Objects.toString(rows.getFirst().get("connector"),"");
        if(!Set.of("ISO8583_TCP_LAB","NAPAS_RETAIL_V1","ACQ_ISO8583_LAB_V1","SOURCE_RETAIL_DEMONSTRATION_V1","SOURCE_RETAIL_EXTERNAL_V1").contains(connector))throw new ApiException(422,"TCP_CONNECTOR_REQUIRED","Chỉ hỗ trợ kết nối TCP cho giao dịch mới");
        return connector;
    }
    @Override public Card forExecution(UUID executionId){
        var rows=db.queryForList("""
            SELECT c.* FROM transaction_executions target JOIN transaction_executions e ON e.id=COALESCE(target.original_execution_id,target.id) JOIN card_inputs c ON e.card_input_id=c.id
            AND e.requested_by=c.requested_by AND e.terminal_id=c.terminal_id AND e.transaction_type=c.transaction_type
            WHERE target.id=? AND e.environment='MOCK'
            AND c.capture_mode='MAGSTRIPE_FIXTURE' AND c.pin_mode='NO_PIN'
            """,executionId);
        if(rows.size()!=1)throw new IllegalStateException("WIRE_CARD_UNAVAILABLE");
        var row=rows.getFirst();
        try {
            var payload=json.readTree(cipher.decrypt((byte[])row.get("encrypted_payload"),row.get("requested_by")+":"+row.get("id")));
            return new Card(payload.path("pan").asText(),payload.path("expiryYymm").asText(),payload.path("track2").asText());
        }catch(Exception e){throw new IllegalStateException("WIRE_CARD_UNAVAILABLE");}
    }
    public Map<String,Object> prepare(UUID user,Input input) {
        return tx.execute(s->{
            context(input.environment(),input.transactionType(),input.terminalId());
            if(!"NO_PIN".equals(input.pinMode()))
                throw new ApiException(422,"PIN_MODE_UNSUPPORTED","Nhánh PIN này chưa được triển khai; hiện chỉ có NO_PIN trong mock");
            String pan,expiry;String track=null;
            UUID profile=null;
            if("MANUAL_PAN".equals(input.captureMode())) {
                if(input.sourceProfileId()!=null)throw new ApiException(400,"AMBIGUOUS_CARD_SOURCE","Nhập PAN tay không nhận hồ sơ thẻ");
                pan=input.pan();expiry=input.expiryYymm();
            } else if("MAGSTRIPE_FIXTURE".equals(input.captureMode())) {
                if(input.pan()!=null||input.expiryYymm()!=null||input.sourceProfileId()==null)
                    throw new ApiException(400,"AMBIGUOUS_CARD_SOURCE","Nhánh thẻ từ chỉ nhận ID hồ sơ thử");
                JsonNode card=null;
                for(JsonNode candidate:catalog.path("cards"))
                    if(input.sourceProfileId().toString().equals(candidate.path("sourceProfileId").asText()))card=candidate;
                if(card==null||db.queryForList("SELECT id FROM test_profiles WHERE id=? AND environment='MOCK' AND active AND credential_ref=? FOR SHARE",
                    input.sourceProfileId(),card.path("credentialRef").asText()).isEmpty())
                    throw new ApiException(422,"CARD_FIXTURE_UNAVAILABLE","Hồ sơ thẻ từ không khả dụng");
                pan=card.path("pan").asText();expiry=card.path("expiryYymm").asText();
                track=card.path("magstripe").path("track2").asText();profile=input.sourceProfileId();
                if(!track.startsWith(pan+"="+expiry)||track.length()>37)
                    throw new ApiException(422,"CARD_FIXTURE_INVALID","Dữ liệu hồ sơ thẻ từ chưa hợp lệ");
            } else throw new ApiException(422,"CAPTURE_MODE_UNSUPPORTED","Cách đọc thẻ này chưa được triển khai");
            validatePan(pan,expiry);
            UUID id=UUID.randomUUID();Instant expires=Instant.now().plusSeconds(600);
            String masked="*".repeat(pan.length()-4)+pan.substring(pan.length()-4);
            try {
                var payload=new LinkedHashMap<String,Object>();payload.put("pan",pan);payload.put("expiryYymm",expiry);
                if(track!=null)payload.put("track2",track);
                byte[] protectedPayload=cipher.encrypt(json.writeValueAsString(payload),user+":"+id);
                db.update("""
                    INSERT INTO card_inputs(id,requested_by,environment,transaction_type,terminal_id,source_profile_id,
                        terminal_type,capture_mode,pin_mode,masked_pan,encrypted_payload,expires_at)
                    VALUES (?,?,'MOCK',?,?,?,(SELECT terminal_type FROM terminals WHERE id=?),?,'NO_PIN',?,?,?)
                    """,id,user,input.transactionType(),input.terminalId(),profile,input.terminalId(),input.captureMode(),masked,protectedPayload,java.sql.Timestamp.from(expires));
            } catch(com.fasterxml.jackson.core.JsonProcessingException e){throw new IllegalStateException("Không chuẩn bị được nguồn thẻ");}
            return Map.<String,Object>of("cardInputId",id,"maskedPan",masked,"captureMode",input.captureMode(),
                "pinMode","NO_PIN","expiresAt",expires);
        });
    }
    private void validatePan(String pan,String expiry) {
        // Chỉ tiếp nhận PAN tổng hợp thuộc dải mock của dự án, không dùng dữ liệu thẻ ngân hàng thật.
        if(pan==null||!pan.matches("999999[0-9]{10}"))
            throw new ApiException(400,"INVALID_TEST_PAN","Dùng PAN thử 16 số bắt đầu bằng 999999");
        int sum=0;
        for(int i=0;i<pan.length();i++) {int d=pan.charAt(i)-'0';if(i%2==0){d*=2;if(d>9)d-=9;}sum+=d;}
        if(sum%10!=0)throw new ApiException(400,"INVALID_TEST_PAN","PAN thử không vượt qua kiểm tra Luhn");
        try {
            if(expiry==null||!expiry.matches("[0-9]{4}"))throw new IllegalArgumentException();
            YearMonth date=YearMonth.of(2000+Integer.parseInt(expiry.substring(0,2)),Integer.parseInt(expiry.substring(2)));
            if(date.isBefore(YearMonth.now(ZoneOffset.UTC)))throw new IllegalArgumentException();
        }catch(Exception e){throw new ApiException(400,"INVALID_EXPIRY","Ngày hết hạn YYMM không hợp lệ hoặc đã hết hạn");}
    }
    @Override public Source resolve(UUID user,UUID id,UUID terminal) {return resolve(user,id,terminal,"RETAIL");}
    @Override public Source resolve(UUID user,UUID id,UUID terminal,String type) {
        // Được gọi trong transaction tiếp nhận execution; khóa nguồn để hai khóa khác nhau không dùng lại cùng nguồn.
        var rows=db.queryForList("SELECT * FROM card_inputs WHERE id=? AND requested_by=? FOR UPDATE",id,user);
        if(rows.isEmpty())throw new ApiException(404,"CARD_INPUT_NOT_FOUND","Không tìm thấy nguồn thẻ thuộc người dùng");
        var row=rows.getFirst();
        if(!type.equals(row.get("transaction_type"))||!terminal.equals(row.get("terminal_id")))throw new ApiException(422,"CARD_INPUT_CONTEXT_MISMATCH","Nguồn thẻ không thuộc POS đã chọn");
        if(!db.queryForList("SELECT id FROM transaction_executions WHERE card_input_id=?",id).isEmpty())
            throw new ApiException(409,"CARD_INPUT_ALREADY_USED","Nguồn thẻ đã dùng; tra cứu giao dịch trước");
        if(!((java.sql.Timestamp)row.get("expires_at")).toInstant().isAfter(Instant.now()))
            throw new ApiException(422,"CARD_INPUT_EXPIRED","Nguồn thẻ hết hạn; chuẩn bị lại trước khi tạo giao dịch");
        // Xác nhận ciphertext còn đọc được; không trả plaintext cho lifecycle, snapshot hoặc API.
        cipher.decrypt((byte[])row.get("encrypted_payload"),user+":"+id);
        UUID profile=(UUID)row.get("source_profile_id");
        String code="MANUAL_PAN",name="Thẻ nhập tay";
        if(profile!=null){
            var profiles=db.queryForList("SELECT code,display_name FROM test_profiles WHERE id=? AND active FOR SHARE",profile);
            if(profiles.isEmpty())throw new ApiException(422,"CARD_FIXTURE_UNAVAILABLE","Hồ sơ thử đã vô hiệu hóa");
            code=profiles.getFirst().get("code").toString();name=profiles.getFirst().get("display_name").toString();
        }
        return new Source(profile,Map.of("profileCode",code,"displayName",name,"maskedIdentifier",row.get("masked_pan"),
            "captureMode",row.get("capture_mode"),"pinMode",row.get("pin_mode"),"cardInputId",id));
    }
}
