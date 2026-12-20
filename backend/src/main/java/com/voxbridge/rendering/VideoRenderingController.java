package com.voxbridge.rendering;

import com.voxbridge.auth.VoxBridgeUserDetails;
import jakarta.validation.Valid;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/jobs/{jobId}")
public class VideoRenderingController {

    private final VideoRenderingService renderingService;

    public VideoRenderingController(VideoRenderingService renderingService) {
        this.renderingService = renderingService;
    }

    @PostMapping("/render")
    public ResponseEntity<Map<String, Object>> startRender(
            @AuthenticationPrincipal VoxBridgeUserDetails principal,
            @PathVariable UUID jobId,
            @Valid @RequestBody RenderRequest request
    ) {
        renderingService.requestOnDemandRender(principal.getId(), jobId, request.mode());
        renderingService.executeOnDemandRenderAsync(jobId, request.mode());
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(Map.of(
                "jobId", jobId,
                "mode", request.mode(),
                "status", "RENDERING_QUEUED"
        ));
    }

    @GetMapping("/rendered")
    public ResponseEntity<List<RenderedVideoResponse>> listRenderedVideos(
            @AuthenticationPrincipal VoxBridgeUserDetails principal,
            @PathVariable UUID jobId
    ) {
        return ResponseEntity.ok(renderingService.listRenderedVideos(principal.getId(), jobId));
    }

    @GetMapping("/rendered/{renderId}/download")
    public ResponseEntity<InputStreamResource> downloadRenderedVideo(
            @AuthenticationPrincipal VoxBridgeUserDetails principal,
            @PathVariable UUID jobId,
            @PathVariable UUID renderId
    ) {
        VideoRenderingService.RenderedDownload download =
                renderingService.openRenderedDownload(principal.getId(), jobId, renderId);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(download.filename()).build().toString())
                .contentType(MediaType.parseMediaType("video/mp4"))
                .contentLength(download.size())
                .body(new InputStreamResource(download.content()));
    }
}
