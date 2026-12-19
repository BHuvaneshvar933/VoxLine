package com.voxbridge.subtitle;

import com.voxbridge.auth.VoxBridgeUserDetails;
import jakarta.validation.Valid;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/jobs/{jobId}")
public class SubtitleController {

    private final SubtitleService subtitleService;

    public SubtitleController(SubtitleService subtitleService) {
        this.subtitleService = subtitleService;
    }

    @GetMapping("/transcript")
    public ResponseEntity<List<TranscriptSegmentResponse>> getTranscript(
            @AuthenticationPrincipal VoxBridgeUserDetails principal,
            @PathVariable UUID jobId
    ) {
        return ResponseEntity.ok(subtitleService.getTranscript(principal.getId(), jobId));
    }

    @GetMapping("/translation")
    public ResponseEntity<List<TranslatedSegmentResponse>> getTranslation(
            @AuthenticationPrincipal VoxBridgeUserDetails principal,
            @PathVariable UUID jobId
    ) {
        return ResponseEntity.ok(subtitleService.getTranslation(principal.getId(), jobId));
    }

    @PatchMapping("/segments/{segmentId}")
    public ResponseEntity<TranslatedSegmentResponse> updateSegment(
            @AuthenticationPrincipal VoxBridgeUserDetails principal,
            @PathVariable UUID jobId,
            @PathVariable UUID segmentId,
            @Valid @RequestBody UpdateSegmentRequest request
    ) {
        return ResponseEntity.ok(subtitleService.updateSegmentTranslation(principal.getId(), jobId, segmentId, request));
    }

    @PostMapping("/subtitles/regenerate")
    public ResponseEntity<List<SubtitleFileResponse>> regenerateSubtitles(
            @AuthenticationPrincipal VoxBridgeUserDetails principal,
            @PathVariable UUID jobId
    ) {
        return ResponseEntity.ok(subtitleService.regenerateSubtitles(principal.getId(), jobId));
    }

    @GetMapping("/subtitles")
    public ResponseEntity<List<SubtitleFileResponse>> listSubtitles(
            @AuthenticationPrincipal VoxBridgeUserDetails principal,
            @PathVariable UUID jobId
    ) {
        return ResponseEntity.ok(subtitleService.listSubtitles(principal.getId(), jobId));
    }

    @GetMapping("/download/{fileId}")
    public ResponseEntity<InputStreamResource> downloadSubtitle(
            @AuthenticationPrincipal VoxBridgeUserDetails principal,
            @PathVariable UUID jobId,
            @PathVariable UUID fileId
    ) {
        SubtitleService.SubtitleDownload download = subtitleService.openSubtitleDownload(principal.getId(), jobId, fileId);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(download.filename()).build().toString())
                .contentType(MediaType.parseMediaType(download.contentType()))
                .body(new InputStreamResource(download.content()));
    }

    @GetMapping("/video")
    public ResponseEntity<InputStreamResource> streamJobVideo(
            @AuthenticationPrincipal VoxBridgeUserDetails principal,
            @PathVariable UUID jobId
    ) {
        SubtitleService.VideoStreamDownload stream = subtitleService.openJobVideoStream(principal.getId(), jobId);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(stream.contentType()))
                .contentLength(stream.size())
                .body(new InputStreamResource(stream.content()));
    }
}
