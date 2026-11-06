package vn.acq.simulator.transaction.api;

import vn.acq.simulator.transaction.ExecutionService;


import java.util.*;
import org.springframework.http.ResponseEntity;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class ExecutionController {
    private final ExecutionService service;

    public ExecutionController(ExecutionService service){this.service=service;}
    private UUID user(Jwt jwt){return service.activeUser(jwt.getSubject());}
    private boolean admin(Jwt jwt){return "ADMIN".equals(jwt.getClaimAsString("role"));}

    @PostMapping("/executions")
    ResponseEntity<?> create(@AuthenticationPrincipal Jwt jwt,@RequestHeader("Idempotency-Key") String key,
                            @RequestBody ExecutionService.Create request){
        UUID user=user(jwt);var result=service.create(user,key,request);
        return ResponseEntity.status(result.created()?202:200)
            .body(service.response(service.owned(result.id(),user,admin(jwt)),user));
    }
    @PostMapping("/executions/resolve")
    Map<String,Object> resolve(@AuthenticationPrincipal Jwt jwt,@RequestHeader("Idempotency-Key") String key){
        UUID user=user(jwt);
        return service.response(service.owned(service.resolve(user,key),user,false),user);
    }
    @GetMapping("/submissions/{key}")
    ResponseEntity<?> submission(@AuthenticationPrincipal Jwt jwt,@PathVariable String key){
        UUID actor=user(jwt);
        var row=service.owned(service.resolve(actor,key),actor,false);
        // Chỉ trả tham chiếu phục hồi; snapshot, số dư và dữ liệu thẻ không thuộc API này.
        return ResponseEntity.ok().header("Cache-Control","no-store").body(Map.of(
            "executionId",row.get("id"),"acceptedAt",((java.sql.Timestamp)row.get("accepted_at")).toInstant().toString(),
            "version",row.get("version")));
    }
    public record CashOutcome(String cashOutcome){}
    @PostMapping("/executions/{id}/cash-outcome")
    Map<String,Object> cash(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@RequestBody CashOutcome request){
        return service.recordCash(user(jwt),id,request.cashOutcome());
    }
    @PostMapping("/executions/{id}/reversals")
    ResponseEntity<?> reverse(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@RequestHeader("Idempotency-Key") String key,@RequestBody ExecutionService.Reversal request){
        UUID actor=user(jwt);var result=service.reverse(actor,key,id,request);
        return ResponseEntity.status(result.created()?202:200).body(service.response(service.owned(result.id(),actor,false),actor));
    }
    @PostMapping("/executions/close-submission")
    Map<String,Object> closeSubmission(@AuthenticationPrincipal Jwt jwt,@RequestHeader("Idempotency-Key") String key){
        return service.closeSubmission(user(jwt),key);
    }
    @GetMapping("/executions/{id}")
    Map<String,Object> detail(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id){
        return service.detail(id,user(jwt),admin(jwt));
    }
    @GetMapping("/executions")
    Map<String,Object> history(@AuthenticationPrincipal Jwt jwt,@RequestParam(required=false) String environment,
        @RequestParam(required=false) String transactionType,@RequestParam(required=false) String terminalType,@RequestParam(defaultValue="0") int page,
        @RequestParam(defaultValue="20") int size){
        return service.history(user(jwt),admin(jwt),environment,transactionType,terminalType,page,size);
    }
}
