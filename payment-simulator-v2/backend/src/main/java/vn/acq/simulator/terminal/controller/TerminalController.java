package vn.acq.simulator.terminal.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import vn.acq.simulator.auth.service.SessionPrincipal;
import vn.acq.simulator.common.api.*;
import vn.acq.simulator.common.security.Actor;
import vn.acq.simulator.terminal.dto.*;
import vn.acq.simulator.terminal.service.TerminalService;

@RestController
@RequestMapping("/api/v1/terminals")
public class TerminalController {
    private final TerminalService terminals;
    private final ApiResponseFactory responses;
    public TerminalController(TerminalService terminals,ApiResponseFactory responses) { this.terminals=terminals;this.responses=responses; }
    private Actor actor(SessionPrincipal principal) { return new Actor(principal.userId(),principal.role()); }
    private <T> ResponseEntity<ApiResponse<T>> result(String code,T data,HttpServletRequest request) {
        return responses.success(code,data,RequestIdFilter.locale(request),RequestIdFilter.requestId(request));
    }
    @GetMapping public ResponseEntity<?> list(@AuthenticationPrincipal SessionPrincipal principal,
            @RequestParam(required=false) String terminalType,@RequestParam(required=false) UUID merchantId,
            @RequestParam(required=false) Boolean active,@RequestParam(required=false) String keyword,
            @RequestParam(required=false) String transactionType,@RequestParam(defaultValue="CATALOG") String purpose,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,HttpServletRequest request) {
        return result("TERMINALS_FETCHED",terminals.list(actor(principal),new TerminalFilter(terminalType,merchantId,active,keyword,transactionType,purpose,page,size)),request);
    }
    @GetMapping("/{id}") public ResponseEntity<?> get(@AuthenticationPrincipal SessionPrincipal principal,@PathVariable UUID id,HttpServletRequest request) {
        return result("TERMINAL_FETCHED",terminals.get(actor(principal),id),request);
    }
    @PostMapping public ResponseEntity<?> create(@AuthenticationPrincipal SessionPrincipal principal,@RequestBody CreateTerminalRequest input,HttpServletRequest request) {
        return result("TERMINAL_CREATED",terminals.create(actor(principal),input),request);
    }
    @PatchMapping("/{id}") public ResponseEntity<?> update(@AuthenticationPrincipal SessionPrincipal principal,@PathVariable UUID id,@RequestBody UpdateTerminalRequest input,HttpServletRequest request) {
        return result("TERMINAL_UPDATED",terminals.update(actor(principal),id,input),request);
    }
    @DeleteMapping("/{id}") public ResponseEntity<?> delete(@AuthenticationPrincipal SessionPrincipal principal,@PathVariable UUID id,HttpServletRequest request) {
        return result("TERMINAL_DELETED",terminals.delete(actor(principal),id),request);
    }
}
