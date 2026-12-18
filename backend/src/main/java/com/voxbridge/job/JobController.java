package com.voxbridge.job;

import com.voxbridge.auth.VoxBridgeUserDetails;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/jobs")
public class JobController {

    private final JobService jobService;

    public JobController(JobService jobService) {
        this.jobService = jobService;
    }

    @PostMapping
    public ResponseEntity<JobResponse> createJob(
            @AuthenticationPrincipal VoxBridgeUserDetails principal,
            @Valid @RequestBody CreateJobRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(jobService.createJob(principal.getId(), request));
    }

    @GetMapping
    public ResponseEntity<List<JobResponse>> listJobs(@AuthenticationPrincipal VoxBridgeUserDetails principal) {
        return ResponseEntity.ok(jobService.listUserJobs(principal.getId()));
    }

    @GetMapping("/{jobId}")
    public ResponseEntity<JobResponse> getJob(
            @AuthenticationPrincipal VoxBridgeUserDetails principal,
            @PathVariable UUID jobId
    ) {
        return ResponseEntity.ok(jobService.getJob(principal.getId(), jobId));
    }

    @GetMapping("/{jobId}/progress")
    public ResponseEntity<JobProgressResponse> getJobProgress(
            @AuthenticationPrincipal VoxBridgeUserDetails principal,
            @PathVariable UUID jobId
    ) {
        return ResponseEntity.ok(jobService.getJobProgress(principal.getId(), jobId));
    }

    @PostMapping("/{jobId}/retry")
    public ResponseEntity<JobResponse> retryJob(
            @AuthenticationPrincipal VoxBridgeUserDetails principal,
            @PathVariable UUID jobId
    ) {
        return ResponseEntity.ok(jobService.retryJob(principal.getId(), jobId));
    }

    @PostMapping("/{jobId}/cancel")
    public ResponseEntity<JobResponse> cancelJob(
            @AuthenticationPrincipal VoxBridgeUserDetails principal,
            @PathVariable UUID jobId
    ) {
        return ResponseEntity.ok(jobService.cancelJob(principal.getId(), jobId));
    }
}
