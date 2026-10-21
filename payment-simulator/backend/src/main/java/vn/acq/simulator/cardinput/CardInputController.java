package vn.acq.simulator.cardinput;

import java.util.Map;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import vn.acq.simulator.auth.CurrentUserService;

@RestController
@RequestMapping("/api/v1")
public class CardInputController {
    private final CardInputService service;
    private final CurrentUserService users;
    public CardInputController(CardInputService service,CurrentUserService users){this.service=service;this.users=users;}
    @GetMapping("/master-data/card-options")
    Map<String,Object> options(@AuthenticationPrincipal Jwt jwt,@RequestParam String environment,
        @RequestParam String transactionType,@RequestParam UUID terminalId){
        users.requireActive(jwt.getSubject());return service.options(environment,transactionType,terminalId);
    }
    @PostMapping("/card-inputs")
    ResponseEntity<?> prepare(@AuthenticationPrincipal Jwt jwt,@RequestBody CardInputService.Input input){
        // Chuẩn bị nguồn không mở socket và không tạo execution tài chính.
        return ResponseEntity.status(201).header("Cache-Control","no-store")
            .body(service.prepare(users.requireActive(jwt.getSubject()),input));
    }
}
