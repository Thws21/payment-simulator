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
        // Chỉ quảng bá POS Retail đã hoạt động; ATM/Cash sẽ mở ở bước nghiệp vụ riêng.
        if(transactionType!=null && !"RETAIL".equals(transactionType))return List.of();
        return db.queryForList("""
            SELECT t.id,t.code,t.name,t.communication_code AS "communicationCode",
                t.terminal_type AS "terminalType",m.name AS "merchantName",t.operator_name AS "operatorName"
            FROM terminals t JOIN merchants m ON m.id=t.merchant_id
            WHERE t.environment=? AND t.active AND m.active AND t.terminal_type='POS'
            AND (NOT EXISTS (SELECT 1 FROM active_configuration_bindings b JOIN connection_versions c ON c.id=b.connection_version_id
                WHERE b.environment=t.environment AND b.transaction_type='RETAIL' AND c.settings->>'connector'='NAPAS_RETAIL_V1')
                OR (t.communication_code ~ '^[ -~]{8}$' AND m.communication_code ~ '^[ -~]{15}$')) ORDER BY t.code
            """,environment);
    }
}
