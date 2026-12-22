package vn.acq.simulator.transaction.controller;
import java.util.UUID;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import vn.acq.simulator.auth.service.SessionPrincipal;
import vn.acq.simulator.common.api.*;
import vn.acq.simulator.common.security.Actor;
import vn.acq.simulator.transaction.dto.ReversalRequest;
import vn.acq.simulator.transaction.service.ReversalService;
@RestController
@RequestMapping("/api/v1/transactions")
public class ReversalController {
    public record ReversalReceipt(UUID transactionId,UUID originalTransactionId,String transactionType,String amountMinor,String deliveryStatus,String reversalOutcome) {}
    private final ReversalService service;private final ApiResponseFactory responses;
    public ReversalController(ReversalService service,ApiResponseFactory responses) {this.service=service;this.responses=responses;}
    @PostMapping("/{id}/reversals") public ResponseEntity<?> create(@AuthenticationPrincipal SessionPrincipal principal,@PathVariable UUID id,@RequestHeader("Idempotency-Key") String key,@RequestBody ReversalRequest input,HttpServletRequest request) {
        var receipt=service.submit(new Actor(principal.userId(),principal.role()),id,key,input);var saved=receipt.resultSnapshot();
        var data=new ReversalReceipt(receipt.transactionId(),UUID.fromString((String)saved.get("originalTransactionId")),(String)saved.get("transactionType"),(String)saved.get("amountMinor"),(String)saved.get("deliveryStatus"),(String)saved.get("reversalOutcome"));
        return responses.success(receipt.replayed()?"REVERSAL_ALREADY_ACCEPTED":"REVERSAL_ACCEPTED",data,RequestIdFilter.locale(request),RequestIdFilter.requestId(request));
    }
}
