package vn.acq.simulator.transaction.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import vn.acq.simulator.auth.service.SessionPrincipal;
import vn.acq.simulator.common.api.*;
import vn.acq.simulator.common.security.Actor;
import vn.acq.simulator.transaction.dto.*;
import vn.acq.simulator.transaction.service.*;

@RestController
@RequestMapping("/api/v1/transactions")
public class TransactionController {
    private static final Set<String> FILTERS=Set.of("transactionType","terminalId","terminalType","deliveryStatus","from","to","keyword","page","size");
    private final TransactionSubmissionService submissions;
    private final TransactionQueryService queries;
    private final ApiResponseFactory responses;
    public TransactionController(TransactionSubmissionService submissions,TransactionQueryService queries,ApiResponseFactory responses) {
        this.submissions=submissions;this.queries=queries;this.responses=responses;
    }
    private Actor actor(SessionPrincipal principal) { return new Actor(principal.userId(),principal.role()); }
    private <T> ResponseEntity<ApiResponse<T>> result(String code,T data,HttpServletRequest request) {
        return responses.success(code,data,RequestIdFilter.locale(request),RequestIdFilter.requestId(request));
    }
    @PostMapping public ResponseEntity<?> create(@AuthenticationPrincipal SessionPrincipal principal,@RequestHeader("Idempotency-Key") String key,
            @RequestBody CreateTransactionRequest input,HttpServletRequest request) {
        var result=submissions.create(actor(principal),key,input);
        return result(result.replayed()?"TRANSACTION_ALREADY_ACCEPTED":"TRANSACTION_ACCEPTED",result.data(),request);
    }
    @GetMapping public ResponseEntity<?> list(@AuthenticationPrincipal SessionPrincipal principal,
            @RequestParam(required=false) String transactionType,@RequestParam(required=false) UUID terminalId,@RequestParam(required=false) String terminalType,
            @RequestParam(required=false) String deliveryStatus,@RequestParam(required=false) Instant from,@RequestParam(required=false) Instant to,
            @RequestParam(required=false) String keyword,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,HttpServletRequest request) {
        if(!FILTERS.containsAll(request.getParameterMap().keySet()) || request.getParameterMap().values().stream().anyMatch(values -> values.length!=1)) throw new ApiException("INVALID_REQUEST");
        return result("TRANSACTIONS_FETCHED",queries.list(actor(principal),new TransactionFilter(transactionType,terminalId,deliveryStatus,from,to,keyword,page,size),terminalType),request);
    }
    @GetMapping("/{id}") public ResponseEntity<?> detail(@AuthenticationPrincipal SessionPrincipal principal,@PathVariable UUID id,HttpServletRequest request) {
        return result("TRANSACTION_FETCHED",queries.detail(actor(principal),id,RequestIdFilter.locale(request)),request);
    }
}
