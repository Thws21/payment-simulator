package vn.acq.simulator;

import java.util.*;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class ExecutionController {
    private final ExecutionService service;
    private final JdbcTemplate db;
    public ExecutionController(ExecutionService service,JdbcTemplate db){this.service=service;this.db=db;}
    private UUID user(Jwt jwt){return service.activeUser(jwt.getSubject());}
    private boolean admin(Jwt jwt){return "ADMIN".equals(jwt.getClaimAsString("role"));}

    @PostMapping("/executions")
    ResponseEntity<?> create(@AuthenticationPrincipal Jwt jwt,@RequestHeader("Idempotency-Key") String key,
                            @RequestBody ExecutionService.Create request){
        UUID user=user(jwt);var result=service.create(user,key,request);
        return ResponseEntity.status(result.created()?202:200)
            .body(service.response(service.owned(result.id(),user,admin(jwt))));
    }
    @PostMapping("/executions/resolve")
    Map<String,Object> resolve(@AuthenticationPrincipal Jwt jwt,@RequestHeader("Idempotency-Key") String key){
        UUID user=user(jwt);
        return service.response(service.owned(service.resolve(user,key),user,false));
    }
    @GetMapping("/executions/{id}")
    Map<String,Object> detail(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id){
        return service.detail(id,user(jwt),admin(jwt));
    }
    @GetMapping("/executions")
    Map<String,Object> history(@AuthenticationPrincipal Jwt jwt,@RequestParam(required=false) String environment,
        @RequestParam(required=false) String transactionType,@RequestParam(defaultValue="0") int page,
        @RequestParam(defaultValue="20") int size){
        return service.history(user(jwt),admin(jwt),environment,transactionType,page,size);
    }
    @GetMapping("/master-data/profiles")
    List<Map<String,Object>> profiles(@AuthenticationPrincipal Jwt jwt,@RequestParam String environment){
        user(jwt);environment(environment);
        return db.queryForList("""
            SELECT id,code,display_name AS "displayName",masked_identifier AS "maskedIdentifier"
            FROM test_profiles WHERE environment=? AND active ORDER BY code
            """,environment);
    }
    @GetMapping("/master-data/terminals")
    List<Map<String,Object>> terminals(@AuthenticationPrincipal Jwt jwt,@RequestParam String environment,
                                      @RequestParam(required=false) String transactionType){
        user(jwt);environment(environment);
        // Slice 1 chỉ quảng bá terminal cho Retail; không giả định Cash/Balance đã chạy được.
        if(transactionType!=null && !"RETAIL".equals(transactionType)) return List.of();
        return db.queryForList("""
            SELECT t.id,t.code,t.name,t.communication_code AS "communicationCode",
                t.terminal_type AS "terminalType",m.name AS "merchantName",t.operator_name AS "operatorName"
            FROM terminals t JOIN merchants m ON m.id=t.merchant_id
            WHERE t.environment=? AND t.active AND m.active AND t.terminal_type='POS' ORDER BY t.code
            """,environment);
    }
    private void environment(String env){
        if(!Set.of("MOCK","WAY4").contains(env))throw new ApiException(400,"INVALID_ENVIRONMENT","Môi trường không hợp lệ");
    }
}
