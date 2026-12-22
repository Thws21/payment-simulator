package vn.acq.simulator.auth.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;
import vn.acq.simulator.auth.dto.*;
import vn.acq.simulator.auth.service.*;
import vn.acq.simulator.common.api.*;

@RestController
@RequestMapping("/api/v1/auth")
public class SessionAuthController {
    private final SessionAuthenticationService auth;
    private final ApiResponseFactory responses;
    private final AdminPasswordService passwords;
    public SessionAuthController(SessionAuthenticationService auth,ApiResponseFactory responses,AdminPasswordService passwords) { this.auth=auth;this.responses=responses;this.passwords=passwords; }
    @PostMapping("/password") public ResponseEntity<?> changePassword(@AuthenticationPrincipal SessionPrincipal principal,
            @Valid @RequestBody ChangePasswordRequest input,HttpServletRequest request,HttpServletResponse response) {
        passwords.change(principal,input.currentPassword(),input.newPassword());
        auth.logout(request,response);
        return success("ADMIN_PASSWORD_CHANGED",null,request);
    }
    @GetMapping("/csrf") public ResponseEntity<?> csrf(CsrfToken token,HttpServletRequest request) {
        return success("CSRF_TOKEN_ISSUED",Map.of("headerName",token.getHeaderName(),"token",token.getToken()),request);
    }
    @PostMapping("/login") public ResponseEntity<?> login(@Valid @RequestBody LoginRequest input,HttpServletRequest request,HttpServletResponse response) {
        return success("LOGIN_SUCCESS",Map.of("user",auth.login(input,request,response)),request);
    }
    @GetMapping("/me") public ResponseEntity<?> me(@AuthenticationPrincipal SessionPrincipal principal,HttpServletRequest request) {
        return success("CURRENT_USER_FETCHED",auth.current(principal),request);
    }
    @PostMapping("/logout") public ResponseEntity<?> logout(HttpServletRequest request,HttpServletResponse response) {
        auth.logout(request,response); return success("LOGOUT_SUCCESS",null,request);
    }
    private <T> ResponseEntity<ApiResponse<T>> success(String code,T data,HttpServletRequest request) {
        return responses.success(code,data,RequestIdFilter.locale(request),RequestIdFilter.requestId(request));
    }
}
