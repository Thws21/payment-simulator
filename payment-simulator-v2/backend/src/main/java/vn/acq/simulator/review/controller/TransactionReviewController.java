package vn.acq.simulator.review.controller;
import java.util.UUID;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import vn.acq.simulator.auth.service.SessionPrincipal;
import vn.acq.simulator.common.api.*;
import vn.acq.simulator.common.security.Actor;
import vn.acq.simulator.review.dto.ReviewRequest;
import vn.acq.simulator.review.service.TransactionReviewService;
@RestController
@RequestMapping("/api/v1/transactions")
public class TransactionReviewController {
    private final TransactionReviewService service;private final ApiResponseFactory responses;
    public TransactionReviewController(TransactionReviewService service,ApiResponseFactory responses) {this.service=service;this.responses=responses;}
    @PostMapping("/{id}/reviews") public ResponseEntity<?> add(@AuthenticationPrincipal SessionPrincipal principal,@PathVariable UUID id,@RequestBody ReviewRequest input,HttpServletRequest request) {
        return responses.success("TRANSACTION_REVIEW_CREATED",service.add(new Actor(principal.userId(),principal.role()),id,input),RequestIdFilter.locale(request),RequestIdFilter.requestId(request));
    }
}
