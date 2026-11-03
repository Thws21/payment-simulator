package vn.acq.simulator.terminal;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import vn.acq.simulator.auth.CurrentUserService;
import vn.acq.simulator.common.EnvironmentValidator;

@RestController
@RequestMapping("/api/v1/master-data/terminals")
public class TerminalController {
    private final JdbcTemplate db;
    private final CurrentUserService users;
    public TerminalController(JdbcTemplate db,CurrentUserService users){this.db=db;this.users=users;}
    @GetMapping
    List<Map<String,Object>> terminals(@AuthenticationPrincipal Jwt jwt,@RequestParam String environment,
                                      @RequestParam(required=false) String transactionType){
        users.requireActive(jwt.getSubject());EnvironmentValidator.requireValid(environment);
        if(Set.of("CASH","BALANCE_INQUIRY").contains(Objects.toString(transactionType,""))){
            return db.queryForList("""
                SELECT t.id,t.code,t.name,t.communication_code AS "communicationCode",t.terminal_type AS "terminalType",
                    m.name AS "merchantName",t.operator_name AS "operatorName"
                FROM terminals t LEFT JOIN merchants m ON m.id=t.merchant_id
                JOIN active_configuration_bindings b ON b.environment=t.environment AND b.transaction_type=?
                JOIN connection_versions c ON c.id=b.connection_version_id
                JOIN connection_profiles p ON p.id=c.profile_id AND p.active
                WHERE t.environment=? AND t.active AND (t.terminal_type='ATM' OR m.active)
                AND (?<>'CASH' OR t.terminal_type='ATM') AND c.settings->>'connector' IN ('MOCK_JSON','ACQ_ISO8583_LAB_V1')
                AND (c.settings->>'connector'='MOCK_JSON' OR (length(t.communication_code)=8 AND ((t.terminal_type='ATM' AND length(t.acceptor_communication_code)=15) OR (t.terminal_type='POS' AND length(m.communication_code)=15)))) ORDER BY t.code
                """,transactionType,environment,transactionType);
        }
        if(transactionType!=null&&!"RETAIL".equals(transactionType))return List.of();
        return db.queryForList("""
            SELECT t.id,t.code,t.name,t.communication_code AS "communicationCode",
                t.terminal_type AS "terminalType",m.name AS "merchantName",t.operator_name AS "operatorName"
            FROM terminals t JOIN merchants m ON m.id=t.merchant_id
            WHERE t.environment=? AND t.active AND m.active AND t.terminal_type='POS'
            AND (NOT EXISTS (SELECT 1 FROM active_configuration_bindings b JOIN connection_versions c ON c.id=b.connection_version_id
                WHERE b.environment=t.environment AND b.transaction_type='RETAIL' AND c.settings->>'connector' IN ('NAPAS_RETAIL_V1','ACQ_ISO8583_LAB_V1'))
                OR (t.communication_code ~ '^[ -~]{8}$' AND m.communication_code ~ '^[ -~]{15}$')) ORDER BY t.code
            """,environment);
    }
}
