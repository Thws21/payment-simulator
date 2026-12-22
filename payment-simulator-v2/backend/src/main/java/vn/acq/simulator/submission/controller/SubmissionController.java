package vn.acq.simulator.submission.controller;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import vn.acq.simulator.auth.service.SessionPrincipal;
import vn.acq.simulator.common.api.*;
import vn.acq.simulator.common.security.Actor;
import vn.acq.simulator.submission.service.SubmissionService;

@RestController
@RequestMapping("/api/v1/submissions")
public class SubmissionController {
    private final SubmissionService submissions;
    private final ApiResponseFactory responses;
    public SubmissionController(SubmissionService submissions,ApiResponseFactory responses) { this.submissions=submissions;this.responses=responses; }
    @GetMapping("/{key}") public ResponseEntity<?> resolve(@AuthenticationPrincipal SessionPrincipal principal,@PathVariable String key,HttpServletRequest request) {
        return responses.success("SUBMISSION_FETCHED",submissions.resolve(new Actor(principal.userId(),principal.role()),key),RequestIdFilter.locale(request),RequestIdFilter.requestId(request));
    }
}
