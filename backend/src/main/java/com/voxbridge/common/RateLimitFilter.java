package com.voxbridge.common;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voxbridge.auth.VoxBridgeUserDetails;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

public class RateLimitFilter extends OncePerRequestFilter {

    private final RateLimitProperties properties;
    private final RateLimitService rateLimitService;
    private final ObjectMapper objectMapper;

    public RateLimitFilter(
            RateLimitProperties properties,
            RateLimitService rateLimitService,
            ObjectMapper objectMapper
    ) {
        this.properties = properties;
        this.rateLimitService = rateLimitService;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        if (!properties.enabled() || !HttpMethod.POST.matches(request.getMethod())) {
            filterChain.doFilter(request, response);
            return;
        }

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof VoxBridgeUserDetails userDetails)) {
            filterChain.doFilter(request, response);
            return;
        }

        String uri = request.getRequestURI();
        String bucketKey = null;
        int limit = 0;

        if ("/api/v1/videos/upload".equals(uri)) {
            bucketKey = "upload:" + userDetails.getId();
            limit = properties.uploadRequestsPerMinute();
        } else if ("/api/v1/jobs".equals(uri)) {
            bucketKey = "job-create:" + userDetails.getId();
            limit = properties.jobCreateRequestsPerMinute();
        }

        if (bucketKey != null && !rateLimitService.tryConsume(bucketKey, limit)) {
            response.setStatus(429);
            response.setHeader("Retry-After", "60");
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            ApiError error = ApiError.of(
                    429,
                    "Too Many Requests",
                    "Rate limit exceeded. Please wait before retrying.",
                    uri
            );
            objectMapper.writeValue(response.getOutputStream(), error);
            return;
        }

        filterChain.doFilter(request, response);
    }
}
