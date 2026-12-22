package vn.acq.simulator.user.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import vn.acq.simulator.auth.service.SessionPrincipal;
import vn.acq.simulator.common.api.*;
import vn.acq.simulator.common.security.Actor;
import vn.acq.simulator.user.dto.*;
import vn.acq.simulator.user.service.TesterService;

@RestController
@RequestMapping("/api/v1/users")
public class TesterController {
    private final TesterService testers;
    private final ApiResponseFactory responses;
    public TesterController(TesterService testers,ApiResponseFactory responses) { this.testers=testers;this.responses=responses; }
    private Actor actor(SessionPrincipal principal) { return new Actor(principal.userId(),principal.role()); }
    private <T> ResponseEntity<ApiResponse<T>> result(String code,T data,HttpServletRequest request) {
        return responses.success(code,data,RequestIdFilter.locale(request),RequestIdFilter.requestId(request));
    }
    @GetMapping public ResponseEntity<?> list(@AuthenticationPrincipal SessionPrincipal principal,@RequestParam(required=false) String role,
            @RequestParam(required=false) String status,@RequestParam(required=false) String keyword,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,HttpServletRequest request) {
        if(role!=null && !"TESTER".equals(role)) throw new ApiException("INVALID_REQUEST");
        return result("TESTERS_FETCHED",testers.list(actor(principal),status,keyword,page,size),request);
    }
    @GetMapping("/{id}") public ResponseEntity<?> get(@AuthenticationPrincipal SessionPrincipal principal,@PathVariable UUID id,HttpServletRequest request) {
        return result("TESTER_FETCHED",testers.get(actor(principal),id),request);
    }
    @PostMapping public ResponseEntity<?> create(@AuthenticationPrincipal SessionPrincipal principal,@RequestBody CreateTesterRequest input,HttpServletRequest request) {
        return result("TESTER_CREATED",testers.create(actor(principal),input),request);
    }
    @PatchMapping("/{id}") public ResponseEntity<?> update(@AuthenticationPrincipal SessionPrincipal principal,@PathVariable UUID id,@RequestBody UpdateTesterRequest input,HttpServletRequest request) {
        return result("TESTER_UPDATED",testers.update(actor(principal),id,input),request);
    }
    @PostMapping("/{id}/lock") public ResponseEntity<?> lock(@AuthenticationPrincipal SessionPrincipal principal,@PathVariable UUID id,HttpServletRequest request) {
        return result("TESTER_LOCKED",testers.lock(actor(principal),id),request);
    }
    @PostMapping("/{id}/unlock") public ResponseEntity<?> unlock(@AuthenticationPrincipal SessionPrincipal principal,@PathVariable UUID id,HttpServletRequest request) {
        return result("TESTER_UNLOCKED",testers.unlock(actor(principal),id),request);
    }
    @PostMapping("/{id}/reset-password") public ResponseEntity<?> reset(@AuthenticationPrincipal SessionPrincipal principal,@PathVariable UUID id,@RequestBody ResetPasswordRequest input,HttpServletRequest request) {
        testers.resetPassword(actor(principal),id,input.newPassword());return result("TESTER_PASSWORD_RESET",null,request);
    }
    @DeleteMapping("/{id}") public ResponseEntity<?> delete(@AuthenticationPrincipal SessionPrincipal principal,@PathVariable UUID id,HttpServletRequest request) {
        return result("TESTER_DELETED",testers.delete(actor(principal),id),request);
    }
}
