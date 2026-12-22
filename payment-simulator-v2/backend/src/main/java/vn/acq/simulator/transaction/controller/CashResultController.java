package vn.acq.simulator.transaction.controller;
import java.util.UUID;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import vn.acq.simulator.auth.service.SessionPrincipal;
import vn.acq.simulator.common.api.*;
import vn.acq.simulator.common.security.Actor;
import vn.acq.simulator.transaction.dto.CashResultRequest;
import vn.acq.simulator.transaction.service.CashResultService;
@RestController
@RequestMapping("/api/v1/transactions")
public class CashResultController {
    public record CashResultView(UUID transactionId,String businessOutcome,String cashOutcome,boolean reversalAllowed) {}
    private final CashResultService service;private final ApiResponseFactory responses;
    public CashResultController(CashResultService service,ApiResponseFactory responses) {this.service=service;this.responses=responses;}
    @PostMapping("/{id}/cash-result") public ResponseEntity<?> record(@AuthenticationPrincipal SessionPrincipal principal,@PathVariable UUID id,@RequestHeader("Idempotency-Key") String key,@RequestBody CashResultRequest input,HttpServletRequest request) {
        var receipt=service.record(new Actor(principal.userId(),principal.role()),id,key,input);var saved=receipt.resultSnapshot();
        var data=new CashResultView(receipt.transactionId(),(String)saved.get("businessOutcome"),(String)saved.get("cashOutcome"),(Boolean)saved.get("reversalAllowed"));
        return responses.success((String)saved.get("code"),data,RequestIdFilter.locale(request),RequestIdFilter.requestId(request));
    }
}
