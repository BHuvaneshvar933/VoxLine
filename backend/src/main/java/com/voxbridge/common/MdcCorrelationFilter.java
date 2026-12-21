package com.voxbridge.common;

import com.voxbridge.auth.VoxBridgeUserDetails;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Populates SLF4J MDC with authenticated userId and path jobId for structured request tracing.
 */
public class MdcCorrelationFilter extends OncePerRequestFilter {

    private static final Pattern JOB_PATH_PATTERN =
            Pattern.compile("^/api/v1/jobs/([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})");

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth != null && auth.getPrincipal() instanceof VoxBridgeUserDetails userDetails) {
                MDC.put("userId", userDetails.getId().toString());
            }
            Matcher matcher = JOB_PATH_PATTERN.matcher(request.getRequestURI());
            if (matcher.find()) {
                MDC.put("jobId", matcher.group(1));
            }
            filterChain.doFilter(request, response);
        } finally {
            MDC.remove("userId");
            MDC.remove("jobId");
        }
    }
}
