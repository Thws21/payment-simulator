package vn.acq.simulator.catalog;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.acq.simulator.auth.CurrentUserService;
import vn.acq.simulator.cardinput.CardInputService;
import vn.acq.simulator.common.EnvironmentValidator;

/** Danh mục công khai dùng chung cho màn hình mới và các API master-data hiện hữu. */
@Service
public class CatalogService {
    private final JdbcTemplate db;
    private final CurrentUserService users;
    private final CardInputService cards;
    private final vn.acq.simulator.transaction.port.ExecutionTransport transport;
    private final com.fasterxml.jackson.databind.ObjectMapper json;
    public CatalogService(JdbcTemplate db,CurrentUserService users,CardInputService cards,vn.acq.simulator.transaction.port.ExecutionTransport transport,com.fasterxml.jackson.databind.ObjectMapper json){this.db=db;this.users=users;this.cards=cards;this.transport=transport;this.json=json;}

    @Transactional
    public Map<String,Object> getCatalog(UUID actor,String environment){
        users.requireActive(actor.toString());EnvironmentValidator.requireValid(environment);
        var capabilities=new ArrayList<Map<String,Object>>();
        for(String[] choice:new String[][]{{"RETAIL","POS"},{"BALANCE_INQUIRY","POS"},{"CASH","ATM"},
                {"BALANCE_INQUIRY","ATM"},{"MINI_STATEMENT","ATM"},{"REVERSAL","POS"},{"REVERSAL","ATM"}})
            capabilities.add(capability(environment,choice[0],choice[1]));
        return Map.of("environment",environment,"mode","MOCK".equals(environment)?"MOCK_LAB":"EXTERNAL_BLOCKED",
            "notice","MOCK".equals(environment)?"Dữ liệu thử nội bộ; NO_PIN trong mock/lab, không xác minh PIN hoặc tích hợp ngân hàng thật.":"Tích hợp ngoài hệ thống chưa được triển khai và xác minh; cần profile và provider bảo mật được duyệt.",
            "terminals",allTerminals(environment),"cards",profiles(environment),
            "currencies",db.queryForList("SELECT code,minor_units AS \"minorUnits\" FROM currencies WHERE code='VND' ORDER BY code"),
            "capabilities",capabilities);
    }

    private Map<String,Object> capability(String environment,String type,String terminalType){
        var result=new LinkedHashMap<String,Object>();
        result.put("transactionType",type);result.put("terminalType",terminalType);
        result.put("amountRequired",Set.of("RETAIL","CASH").contains(type));
        result.put("currency","VND");result.put("securityMode","UNAVAILABLE");
        result.put("terminalIds",List.of());result.put("cardIds",List.of());
        if(!"MOCK".equals(environment))return blocked(result,"EXTERNAL_INTEGRATION_UNAVAILABLE","Chưa có tích hợp ngoài hệ thống và provider bảo mật đã xác minh");
        if("MINI_STATEMENT".equals(type))return blocked(result,"NOT_IMPLEMENTED","Mini Statement chưa được triển khai");
        // Reversal luôn cần snapshot và eligibility của execution gốc; catalog không cấp quyền đảo chung.
        if("REVERSAL".equals(type))return blocked(result,"ORIGINAL_EXECUTION_REQUIRED","Tra cứu giao dịch gốc để nhận quyền và lý do reversal hiện hành");
        var bindings=db.queryForList("""
            SELECT c.settings,c.settings->>'connector' AS connector,c.settings->>'requiresPin' AS requires_pin,
                c.settings->>'requiresMac' AS requires_mac,t.definition->>'implemented' AS implemented
            FROM active_configuration_bindings b JOIN connection_versions c ON c.id=b.connection_version_id
            JOIN connection_profiles p ON p.id=c.profile_id AND p.active
            JOIN message_template_versions t ON t.id=b.message_template_version_id
            WHERE b.environment=? AND b.transaction_type=?
            """,environment,type);
        if(bindings.isEmpty())return blocked(result,"CONFIGURATION_MISSING","Chưa có binding/profile hoạt động cho nghiệp vụ");
        var binding=bindings.getFirst();String connector=Objects.toString(binding.get("connector"),"");
        boolean sourceDemo="SOURCE_RETAIL_DEMONSTRATION_V1".equals(connector);
        if("SOURCE_RETAIL_EXTERNAL_V1".equals(connector))return blocked(result,"EXTERNAL_INTEGRATION_UNAVAILABLE","Runtime ngoài chưa được xác minh");
        boolean iso=sourceDemo||Set.of("NAPAS_RETAIL_V1","ACQ_ISO8583_LAB_V1").contains(connector);
        boolean implemented="RETAIL".equals(type)?Set.of("MOCK_JSON","ISO8583_TCP_LAB","NAPAS_RETAIL_V1","ACQ_ISO8583_LAB_V1","SOURCE_RETAIL_DEMONSTRATION_V1").contains(connector):Set.of("MOCK_JSON","ACQ_ISO8583_LAB_V1").contains(connector);
        if(!implemented||"false".equals(binding.get("implemented")))return blocked(result,"PROFILE_UNSUPPORTED","Profile này chưa triển khai nghiệp vụ được chọn");
        if(iso&&(!"false".equals(binding.get("requires_pin"))||!"false".equals(binding.get("requires_mac"))))
            return blocked(result,"SECURITY_PROVIDER_REQUIRED","Profile yêu cầu PIN/MAC hoặc chưa xác nhận ngoại lệ lab; chưa có provider được duyệt");
        if(sourceDemo)try{
            // Chỉ kiểm tra metadata không I/O; danh mục không biến TCP thành runtime READY.
            transport.validatePreparation(json.readValue(binding.get("settings").toString(),new com.fasterxml.jackson.core.type.TypeReference<Map<String,Object>>(){}));
        }catch(Exception invalid){return blocked(result,"SOURCE_PROFILE_UNAVAILABLE","Cấu hình source demonstration chưa hợp lệ");}
        var eligible=terminals(environment,type).stream().filter(t->terminalType.equals(t.get("terminalType"))).toList();
        result.put("terminalIds",eligible.stream().map(t->t.get("id")).toList());
        if(eligible.isEmpty())return blocked(result,"TERMINAL_UNAVAILABLE","Không có terminal/merchant hoạt động phù hợp profile");
        List<? extends Map<?,?>> eligibleCards=profiles(environment);
        if(iso){
            var options=cards.options(environment,type,(UUID)eligible.getFirst().get("id"));
            eligibleCards=((List<?>)options.get("profiles")).stream().map(p->(Map<?,?>)p).toList();
        }
        if(eligibleCards.isEmpty())return blocked(result,"CARD_SOURCE_UNAVAILABLE","Chưa có provider nguồn thẻ thử hoạt động phù hợp profile");
        result.put("cardIds",eligibleCards.stream().map(p->p.get("id")).toList());
        result.put("securityMode","MOCK_JSON".equals(connector)?"NO_PIN_MOCK_ONLY":"NO_PIN_NO_MAC_LAB");
        result.put("sourceMode",iso?"MAGSTRIPE_FIXTURE":"TEST_PROFILE");
        result.put("available",true);result.put("reasonCode","MOCK_LAB_ONLY");result.put("reason","Chỉ khả dụng trong mock/lab nội bộ; không xác nhận kết nối hoặc nghiệp vụ ngân hàng thật");
        return result;
    }
    private Map<String,Object> blocked(Map<String,Object> result,String code,String reason){
        result.put("available",false);result.put("reasonCode",code);result.put("reason",reason);return result;
    }
    private static final String TERMINAL_FIELDS="""
        SELECT t.id,t.code,t.name,t.communication_code AS "communicationCode",t.terminal_type AS "terminalType",
            t.merchant_id AS "merchantId",m.code AS "merchantCode",m.name AS "merchantName",
            m.communication_code AS "merchantCommunicationCode",t.operator_name AS "operatorName",
            t.acceptor_communication_code AS "acceptorCommunicationCode"
        """;
    private List<Map<String,Object>> allTerminals(String environment){
        return db.queryForList(TERMINAL_FIELDS+"""
            FROM terminals t LEFT JOIN merchants m ON m.id=t.merchant_id
            WHERE t.environment=? AND t.active AND (t.terminal_type='ATM' OR m.active) ORDER BY t.code
            """,environment);
    }
    public List<Map<String,Object>> terminals(String environment,String transactionType){
        EnvironmentValidator.requireValid(environment);
        if(Set.of("CASH","BALANCE_INQUIRY").contains(Objects.toString(transactionType,""))){
            return db.queryForList(TERMINAL_FIELDS+"""
                FROM terminals t LEFT JOIN merchants m ON m.id=t.merchant_id
                JOIN active_configuration_bindings b ON b.environment=t.environment AND b.transaction_type=?
                JOIN connection_versions c ON c.id=b.connection_version_id
                JOIN connection_profiles p ON p.id=c.profile_id AND p.active
                WHERE t.environment=? AND t.active AND (t.terminal_type='ATM' OR m.active)
                AND (?<>'CASH' OR t.terminal_type='ATM') AND c.settings->>'connector' IN ('MOCK_JSON','ACQ_ISO8583_LAB_V1')
                AND (c.settings->>'connector'='MOCK_JSON' OR (t.communication_code ~ '^[ -~]{8}$' AND ((t.terminal_type='ATM' AND t.acceptor_communication_code ~ '^[ -~]{15}$') OR (t.terminal_type='POS' AND m.communication_code ~ '^[ -~]{15}$')))) ORDER BY t.code
                """,transactionType,environment,transactionType);
        }
        if(transactionType!=null&&!"RETAIL".equals(transactionType))return List.of();
        return db.queryForList(TERMINAL_FIELDS+"""
            FROM terminals t JOIN merchants m ON m.id=t.merchant_id
            WHERE t.environment=? AND t.active AND m.active AND t.terminal_type='POS'
            AND (NOT EXISTS (SELECT 1 FROM active_configuration_bindings b JOIN connection_versions c ON c.id=b.connection_version_id
                WHERE b.environment=t.environment AND b.transaction_type='RETAIL' AND c.settings->>'connector' IN ('NAPAS_RETAIL_V1','ACQ_ISO8583_LAB_V1','SOURCE_RETAIL_DEMONSTRATION_V1','SOURCE_RETAIL_EXTERNAL_V1'))
                OR (t.communication_code ~ '^[ -~]{8}$' AND m.communication_code ~ '^[ -~]{15}$')) ORDER BY t.code
            """,environment);
    }
    public List<Map<String,Object>> profiles(String environment){
        EnvironmentValidator.requireValid(environment);
        var profiles=db.queryForList("""
            SELECT id,code,display_name AS "displayName",masked_identifier AS "maskedIdentifier"
            FROM test_profiles WHERE environment=? AND active ORDER BY code
            """,environment);
        profiles.forEach(p->p.put("maskedIdentifier",CardInputService.maskedIdentifier(p.get("maskedIdentifier"))));
        return profiles;
    }
}
