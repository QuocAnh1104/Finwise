package com.finwise.web;

import com.finwise.common.ApiResponse;
import com.finwise.common.Times;
import com.finwise.security.AuthUser;
import com.finwise.service.AlertSettingsService;
import com.finwise.service.AnalyticsService;
import com.finwise.service.DashboardService;
import com.finwise.service.ForecastService;
import com.finwise.service.NotificationService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** DASH-01, AN-01 … AN-03, NOTI-01 … NOTI-04, ALRT-01 … ALRT-03, FC-01. */
@RestController
public class AnalyticsController {

    private final DashboardService dashboard;
    private final AnalyticsService analytics;
    private final NotificationService notifications;
    private final AlertSettingsService alertSettings;
    private final ForecastService forecast;

    public AnalyticsController(DashboardService dashboard, AnalyticsService analytics, NotificationService notifications,
                               AlertSettingsService alertSettings, ForecastService forecast) {
        this.dashboard = dashboard;
        this.analytics = analytics;
        this.notifications = notifications;
        this.alertSettings = alertSettings;
        this.forecast = forecast;
    }

    @GetMapping("/dashboard")
    public ApiResponse dashboard(@AuthenticationPrincipal AuthUser u, @RequestParam(required = false) String month) {
        return ApiResponse.of(dashboard.dashboard(u.id(), Times.parseMonth("month", month)));
    }

    @GetMapping("/analytics/spending")
    public ApiResponse spending(@AuthenticationPrincipal AuthUser u, @RequestParam(required = false) String period,
                                @RequestParam(required = false) String month, @RequestParam(required = false) String dateFrom,
                                @RequestParam(required = false) String dateTo, @RequestParam(required = false) List<String> accountId) {
        return ApiResponse.of(analytics.spending(u.id(), analytics.period(period, month, dateFrom, dateTo), accountId));
    }

    @GetMapping("/analytics/income")
    public ApiResponse income(@AuthenticationPrincipal AuthUser u, @RequestParam(required = false) String period,
                              @RequestParam(required = false) String month, @RequestParam(required = false) String dateFrom,
                              @RequestParam(required = false) String dateTo, @RequestParam(required = false) List<String> accountId) {
        return ApiResponse.of(analytics.income(u.id(), analytics.period(period, month, dateFrom, dateTo), accountId));
    }

    @GetMapping("/analytics/cashflow")
    public ApiResponse cashflow(@AuthenticationPrincipal AuthUser u, @RequestParam(required = false) String period,
                                @RequestParam(required = false) String month, @RequestParam(required = false) String dateFrom,
                                @RequestParam(required = false) String dateTo, @RequestParam(required = false) List<String> accountId) {
        return ApiResponse.of(analytics.cashflow(u.id(), analytics.period(period, month, dateFrom, dateTo), accountId));
    }

    @GetMapping("/notifications")
    public ApiResponse notifications(@AuthenticationPrincipal AuthUser u, @RequestParam(required = false) String type,
                                     @RequestParam(defaultValue = "false") boolean unreadOnly,
                                     @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer pageSize) {
        Map<String, Object> r = notifications.list(u.id(), type, unreadOnly, page, pageSize);
        return ApiResponse.of(r.get("data"), r.get("meta"));
    }

    @GetMapping("/notifications/unread-count")
    public ApiResponse unread(@AuthenticationPrincipal AuthUser u) {
        return ApiResponse.of(Map.of("unreadCount", notifications.unreadCount(u.id())));
    }

    @PostMapping("/notifications/{notificationId}/read")
    public ApiResponse read(@AuthenticationPrincipal AuthUser u, @PathVariable String notificationId) {
        return ApiResponse.of(notifications.markRead(u.id(), notificationId));
    }

    @PostMapping("/notifications/read-all")
    public ApiResponse readAll(@AuthenticationPrincipal AuthUser u, @RequestBody(required = false) Map<String, Object> body) {
        Object type = body == null ? null : body.get("type");
        return ApiResponse.of(notifications.markAllRead(u.id(), type == null ? null : type.toString()));
    }

    @GetMapping("/alert-settings")
    public ApiResponse alertSettings(@AuthenticationPrincipal AuthUser u) {
        return ApiResponse.of(alertSettings.get(u.id()));
    }

    @PutMapping("/alert-settings")
    public ApiResponse saveAlertSettings(@AuthenticationPrincipal AuthUser u, @RequestBody Map<String, Object> body) {
        return ApiResponse.of(alertSettings.put(u.id(), body));
    }

    @PostMapping("/alert-settings/reset")
    public ApiResponse resetAlertSettings(@AuthenticationPrincipal AuthUser u) {
        return ApiResponse.of(alertSettings.reset(u.id()));
    }

    @GetMapping("/forecast/spending")
    public ApiResponse forecast(@AuthenticationPrincipal AuthUser u, @RequestParam(required = false) String month) {
        return ApiResponse.of(forecast.spending(u.id(), month));
    }
}
