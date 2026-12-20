package com.example.tems.Tems.controller;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

import jakarta.servlet.http.HttpServletRequest;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.example.tems.Tems.cbm.CbmDashboardApi;
import com.example.tems.Tems.cbm.CbmDashboardStore;

/**
 * Read-only endpoints for CBM's election dashboard (the micro service Miracle builds). They show what polling unit
 * supervisors send over USSD: observations, incident reports and results.
 *
 * Switched OFF until the environment variable CBM_DASHBOARD_API_KEY holds a key of at least 24 characters. Every call
 * must send that key in the X-API-Key header (never in the address, so it does not end up in logs). Supervisor phone
 * numbers are masked unless CBM_DASHBOARD_SHOW_PHONE=true. Nothing here changes data.
 *
 * GET /api/v1/cbm/election/observations    GET .../reports (also .../incidents)    GET .../results
 * GET /api/v1/cbm/election/summary         GET .../meta
 */
@RestController
@RequestMapping("/api/v1/cbm/election")
public class CbmDashboardController {
    private static final Logger LOG = LoggerFactory.getLogger(CbmDashboardController.class);

    @Value("${cbm.dashboard.api-key:}")
    private String apiKey = "";

    @Value("${cbm.dashboard.show-phone:false}")
    private boolean showPhone = false;

    private final DashboardGeography geography;
    private final CbmDashboardStore service;

    @Autowired
    public CbmDashboardController(CbmDashboardStore service, DashboardGeography geography) {
        this.geography = geography;
        this.service = service;
    }

    @GetMapping("/observations")
    public ResponseEntity<Map<String, Object>> observations(
            @RequestParam Map<String, String> params,
            @RequestHeader(value = "X-API-Key", required = false) String key,
            HttpServletRequest request) {
        return respond("observations", key, request, area -> service.observations(area.submissions(params), showPhone));
    }

    @GetMapping({"/reports", "/incidents"})
    public ResponseEntity<Map<String, Object>> reports(
            @RequestParam Map<String, String> params,
            @RequestHeader(value = "X-API-Key", required = false) String key,
            HttpServletRequest request) {
        return respond("reports", key, request, area -> service.reports(area.submissions(params), showPhone));
    }

    @GetMapping("/results")
    public ResponseEntity<Map<String, Object>> results(
            @RequestParam Map<String, String> params,
            @RequestHeader(value = "X-API-Key", required = false) String key,
            HttpServletRequest request) {
        return respond("results", key, request, area -> service.results(area.submissions(params), showPhone));
    }

    @GetMapping("/summary")
    public ResponseEntity<Map<String, Object>> summary(
            @RequestHeader(value = "X-API-Key", required = false) String key,
            HttpServletRequest request) {
        return respond("summary", key, request, area -> { area.requireNational(); return service.summary(); });
    }

    @GetMapping("/meta")
    public ResponseEntity<Map<String, Object>> meta(
            @RequestHeader(value = "X-API-Key", required = false) String key,
            HttpServletRequest request) {
        return respond("meta", key, request, area -> CbmDashboardApi.meta());
    }

    private ResponseEntity<Map<String, Object>> respond(String what, String key, HttpServletRequest request,
                                                        Function<DashboardGeography.Area, Map<String, Object>> body) {
        CbmDashboardApi.Auth auth = CbmDashboardApi.authorize(apiKey, key);
        if (auth == CbmDashboardApi.Auth.DISABLED) {
            return json(503, error("The dashboard API is not switched on."));
        }
        if (auth == CbmDashboardApi.Auth.DENIED) {
            // Never log the key itself, only that a call was refused and from where.
            LOG.warn("cbm_dashboard rejected what={} reason=bad_or_missing_key source_ip={}", what, clientIp(request));
            return json(401, error("Missing or wrong X-API-Key."));
        }
        try {
            return json(200, body.apply(geography.verify(apiKey)));
        } catch (DashboardGeography.Denied e) {
            return json(403, Map.of("error","Geographic access denied."));
        } catch (DashboardGeography.Unconfigured e) {
            return json(503, Map.of("error","Geographic access is not configured."));
        } catch (CbmDashboardApi.BadRequestException e) {
            return json(400, error(e.getMessage()));
        } catch (RuntimeException e) {
            LOG.error("cbm_dashboard failed what={}", what, e);
            return json(500, error("The data could not be read."));
        }
    }

    private static Map<String, Object> error(String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", message);
        return body;
    }

    private static ResponseEntity<Map<String, Object>> json(int status, Map<String, Object> body) {
        return ResponseEntity.status(status)
            .header("Cache-Control", "no-store")
            .header("X-Content-Type-Options", "nosniff")
            .body(body);
    }

    private static String clientIp(HttpServletRequest request) {
        if (request == null) return "unknown";
        String real = request.getHeader("X-Real-IP");
        if (real != null && !real.isBlank()) return real.trim();
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) return forwarded.split(",")[0].trim();
        return request.getRemoteAddr();
    }
}
