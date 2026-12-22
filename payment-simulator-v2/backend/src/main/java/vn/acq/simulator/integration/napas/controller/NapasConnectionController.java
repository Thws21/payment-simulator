package vn.acq.simulator.integration.napas.controller;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import vn.acq.simulator.auth.service.SessionPrincipal;
import vn.acq.simulator.common.api.*;
import vn.acq.simulator.integration.napas.NapasConnectionManager;
import vn.acq.simulator.integration.napas.dto.ControlActor;
import vn.acq.simulator.user.service.UserAccessService;

@RestController
@RequestMapping("/api/v1/system/napas-connection")
public class NapasConnectionController {
    private final NapasConnectionManager manager;
    private final UserAccessService users;
    private final ApiResponseFactory responses;
    public NapasConnectionController(NapasConnectionManager manager,UserAccessService users,ApiResponseFactory responses) {
        this.manager=manager;this.users=users;this.responses=responses;
    }
    private void admin(SessionPrincipal principal) { if(!users.requireActive(principal.userId()).isAdmin()) throw new ApiException("ACCESS_DENIED"); }
    private void noInput(HttpServletRequest request) {
        if(!request.getParameterMap().isEmpty() || request.getContentLengthLong()>0 || request.getHeader("Transfer-Encoding")!=null) throw new ApiException("INVALID_REQUEST");
    }
    @GetMapping public ResponseEntity<?> status(@AuthenticationPrincipal SessionPrincipal principal,HttpServletRequest request) {
        admin(principal);noInput(request);return responses.success("NAPAS_CONNECTION_STATUS_FETCHED",manager.snapshot(),RequestIdFilter.locale(request),RequestIdFilter.requestId(request));
    }
    @PostMapping("/{action:connect|disconnect}") public ResponseEntity<?> command(@AuthenticationPrincipal SessionPrincipal principal,@PathVariable String action,HttpServletRequest request) {
        admin(principal);noInput(request);var actor=new ControlActor(principal.userId(),ControlActor.Source.WEB);
        var receipt="connect".equals(action)?manager.connect(actor):manager.disconnect(actor);
        return responses.success(receipt.code(),receipt.state(),RequestIdFilter.locale(request),RequestIdFilter.requestId(request));
    }
}
