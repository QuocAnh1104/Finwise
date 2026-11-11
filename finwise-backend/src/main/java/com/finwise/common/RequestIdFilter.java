package com.finwise.common;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Gắn {@code X-Request-Id} cho mọi phản hồi (API_CONTRACT §1 "Truy vết"), đặt ngôn ngữ theo Accept-Language,
 * và ghi số liệu thời gian phản hồi cho ADM-05.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestIdFilter extends OncePerRequestFilter {

    public static final String ATTR = "requestId";

    private final ApiMetrics metrics;

    public RequestIdFilter(ApiMetrics metrics) {
        this.metrics = metrics;
    }

    public static String current() {
        String id = MDC.get(ATTR);
        return id == null ? "req_" + Ids.token(9) : id;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String id = "req_" + Ids.token(9).replace('-', 'x').replace('_', 'y');
        long started = System.nanoTime();
        MDC.put(ATTR, id);
        request.setAttribute(ATTR, id);
        response.setHeader("X-Request-Id", id);
        Lang.set(request.getHeader("Accept-Language"));
        try {
            chain.doFilter(request, response);
        } finally {
            if (request.getRequestURI().startsWith("/api/") && !request.getRequestURI().endsWith("/messages")) {
                metrics.record((int) ((System.nanoTime() - started) / 1_000_000), response.getStatus());
            }
            MDC.remove(ATTR);
            Lang.clear();
        }
    }
}
