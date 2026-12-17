package com.voxbridge.video;

import com.voxbridge.auth.VoxBridgeUserDetails;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/videos")
public class VideoController {

    private final VideoService videoService;

    public VideoController(VideoService videoService) {
        this.videoService = videoService;
    }

    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<VideoUploadResponse> upload(
            @AuthenticationPrincipal VoxBridgeUserDetails principal,
            @RequestParam("file") MultipartFile file
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(videoService.uploadVideo(principal.getId(), file));
    }

    @GetMapping
    public ResponseEntity<List<VideoUploadResponse>> list(@AuthenticationPrincipal VoxBridgeUserDetails principal) {
        return ResponseEntity.ok(videoService.listUserVideos(principal.getId()));
    }

    @GetMapping("/{videoId}")
    public ResponseEntity<VideoUploadResponse> get(
            @AuthenticationPrincipal VoxBridgeUserDetails principal,
            @PathVariable UUID videoId
    ) {
        return ResponseEntity.ok(videoService.getUserVideo(principal.getId(), videoId));
    }
}
