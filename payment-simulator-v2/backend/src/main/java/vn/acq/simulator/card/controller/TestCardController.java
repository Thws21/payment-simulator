package vn.acq.simulator.card.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import vn.acq.simulator.auth.service.SessionPrincipal;
import vn.acq.simulator.common.api.*;
import vn.acq.simulator.common.security.Actor;
import vn.acq.simulator.card.dto.TestCardRequest;
import vn.acq.simulator.card.service.TestCardService;

@RestController
@RequestMapping("/api/v1/test-cards")
public class TestCardController {
    private final TestCardService cards;
    private final ApiResponseFactory responses;
    public TestCardController(TestCardService cards,ApiResponseFactory responses) { this.cards=cards;this.responses=responses; }
    private Actor actor(SessionPrincipal principal) { return new Actor(principal.userId(),principal.role()); }
    private <T> ResponseEntity<ApiResponse<T>> result(String code,T data,HttpServletRequest request) {
        return responses.success(code,data,RequestIdFilter.locale(request),RequestIdFilter.requestId(request));
    }
    @GetMapping public ResponseEntity<?> list(@AuthenticationPrincipal SessionPrincipal principal,
            @RequestParam(required=false) Boolean active,@RequestParam(required=false) String keyword,
            @RequestParam(required=false) String purpose,@RequestParam(required=false) String responsible,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,HttpServletRequest request) {
        if(purpose!=null && !"TRANSACTION".equals(purpose)) throw new ApiException("INVALID_REQUEST");
        return result("TEST_CARDS_FETCHED",cards.list(actor(principal),active,keyword,page,size,"TRANSACTION".equals(purpose),responsible),request);
    }
    public record AssignmentRequest(@com.fasterxml.jackson.annotation.JsonProperty(required=true) UUID testerId) {}
    @PutMapping("/{id}/assignment") public ResponseEntity<?> assign(@AuthenticationPrincipal SessionPrincipal principal,
            @PathVariable UUID id,@RequestBody AssignmentRequest input,HttpServletRequest request) {
        if(input==null) throw new ApiException("INVALID_REQUEST");
        return result("TEST_CARD_ASSIGNMENT_UPDATED",cards.assign(actor(principal),id,input.testerId()),request);
    }
    @GetMapping("/{id}") public ResponseEntity<?> get(@AuthenticationPrincipal SessionPrincipal principal,@PathVariable UUID id,HttpServletRequest request) {
        return result("TEST_CARD_FETCHED",cards.get(actor(principal),id),request);
    }
    @PostMapping public ResponseEntity<?> create(@AuthenticationPrincipal SessionPrincipal principal,@RequestBody TestCardRequest input,HttpServletRequest request) {
        return result("TEST_CARD_CREATED",cards.create(actor(principal),input),request);
    }
    @PatchMapping("/{id}") public ResponseEntity<?> update(@AuthenticationPrincipal SessionPrincipal principal,@PathVariable UUID id,@RequestBody TestCardRequest input,HttpServletRequest request) {
        return result("TEST_CARD_UPDATED",cards.update(actor(principal),id,input),request);
    }
    @PostMapping("/{id}/reveal") public ResponseEntity<?> reveal(@AuthenticationPrincipal SessionPrincipal principal,@PathVariable UUID id,HttpServletRequest request) {
        return result("TEST_CARD_DATA_REVEALED",cards.reveal(actor(principal),id),request);
    }
    @DeleteMapping("/{id}") public ResponseEntity<?> delete(@AuthenticationPrincipal SessionPrincipal principal,@PathVariable UUID id,HttpServletRequest request) {
        return result("TEST_CARD_DELETED",cards.delete(actor(principal),id),request);
    }
}
