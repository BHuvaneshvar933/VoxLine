package com.voxbridge.notification;

import com.voxbridge.auth.VoxBridgeUserDetails;
import com.voxbridge.job.JobProgressResponse;
import com.voxbridge.job.JobService;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/jobs")
public class JobNotificationController {

    private final JobService jobService;
    private final JobSseRegistry sseRegistry;

    public JobNotificationController(JobService jobService, JobSseRegistry sseRegistry) {
        this.jobService = jobService;
        this.sseRegistry = sseRegistry;
    }

    @GetMapping(value = "/{jobId}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter subscribeToJobEvents(
            @AuthenticationPrincipal VoxBridgeUserDetails principal,
            @PathVariable UUID jobId
    ) {
        JobProgressResponse initial = jobService.getJobProgress(principal.getId(), jobId);
        return sseRegistry.subscribe(jobId, initial);
    }
}
