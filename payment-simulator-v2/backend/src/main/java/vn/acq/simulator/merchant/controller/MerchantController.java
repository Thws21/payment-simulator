package vn.acq.simulator.merchant.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import vn.acq.simulator.auth.service.SessionPrincipal;
import vn.acq.simulator.common.api.*;
import vn.acq.simulator.common.security.Actor;
import vn.acq.simulator.merchant.dto.MerchantRequest;
import vn.acq.simulator.merchant.service.MerchantService;

@RestController
@RequestMapping("/api/v1/merchants")
public class MerchantController {
    private final MerchantService merchants;
    private final ApiResponseFactory responses;
    public MerchantController(MerchantService merchants,ApiResponseFactory responses) { this.merchants=merchants;this.responses=responses; }
    private Actor actor(SessionPrincipal principal) { return new Actor(principal.userId(),principal.role()); }
    private <T> ResponseEntity<ApiResponse<T>> result(String code,T data,HttpServletRequest request) {
        return responses.success(code,data,RequestIdFilter.locale(request),RequestIdFilter.requestId(request));
    }
    @GetMapping public ResponseEntity<?> list(@AuthenticationPrincipal SessionPrincipal principal,
            @RequestParam(required=false) String keyword,@RequestParam(required=false) Boolean active,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,HttpServletRequest request) {
        return result("MERCHANTS_FETCHED",merchants.list(actor(principal),keyword,active,page,size),request);
    }
    @GetMapping("/{id}") public ResponseEntity<?> get(@AuthenticationPrincipal SessionPrincipal principal,@PathVariable UUID id,HttpServletRequest request) {
        return result("MERCHANT_FETCHED",merchants.get(actor(principal),id),request);
    }
    @PostMapping public ResponseEntity<?> create(@AuthenticationPrincipal SessionPrincipal principal,@RequestBody MerchantRequest input,HttpServletRequest request) {
        return result("MERCHANT_CREATED",merchants.create(actor(principal),input),request);
    }
    @PatchMapping("/{id}") public ResponseEntity<?> update(@AuthenticationPrincipal SessionPrincipal principal,@PathVariable UUID id,@RequestBody MerchantRequest input,HttpServletRequest request) {
        return result("MERCHANT_UPDATED",merchants.update(actor(principal),id,input),request);
    }
    @DeleteMapping("/{id}") public ResponseEntity<?> delete(@AuthenticationPrincipal SessionPrincipal principal,@PathVariable UUID id,HttpServletRequest request) {
        return result("MERCHANT_DELETED",merchants.delete(actor(principal),id),request);
    }
}
