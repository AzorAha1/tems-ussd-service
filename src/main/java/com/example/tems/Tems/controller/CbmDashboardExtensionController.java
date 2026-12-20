package com.example.tems.Tems.controller;

import com.example.tems.Tems.cbm.CbmDashboardApi;
import com.example.tems.Tems.service.CbmDashboardExtensionService;
import java.util.Map;
import java.util.function.Function;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/cbm/election")
public class CbmDashboardExtensionController {
    private final DashboardGeography geography;
    private final CbmDashboardExtensionService service;
    @Value("${cbm.dashboard.api-key:}") private String apiKey = "";
    @Value("${cbm.dashboard.show-phone:false}") private boolean showPhone;
    public CbmDashboardExtensionController(CbmDashboardExtensionService service, DashboardGeography geography) { this.geography = geography; this.service = service; }
    @GetMapping("/geography/{level}")
    public ResponseEntity<Map<String, Object>> geography(@PathVariable String level, @RequestParam Map<String, String> params,
        @RequestHeader(value="X-API-Key", required=false) String key) {
        return respond(key, area -> area.lookup(service, level, params));
    }
    @GetMapping("/polling-units")
    public ResponseEntity<Map<String, Object>> pollingUnits(@RequestParam Map<String, String> params,
        @RequestHeader(value="X-API-Key", required=false) String key) {
        return respond(key, area -> service.pollingUnits(area.codes(service, params, true)));
    }
    @GetMapping("/submission-counts")
    public ResponseEntity<Map<String, Object>> counts(@RequestParam Map<String, String> params,
        @RequestHeader(value="X-API-Key", required=false) String key) {
        return respond(key, area -> service.submissionCounts(area.submissions(params)));
    }
    @GetMapping("/snapshot")
    public ResponseEntity<Map<String, Object>> snapshot(@RequestParam Map<String, String> params,
        @RequestHeader(value="X-API-Key", required=false) String key) {
        return respond(key, area -> service.snapshot(params.getOrDefault("resource", "results"), area.submissions(params), showPhone));
    }
    private ResponseEntity<Map<String, Object>> respond(String key, Function<DashboardGeography.Area, Map<String, Object>> body) {
        var auth = CbmDashboardApi.authorize(apiKey, key);
        if (auth == CbmDashboardApi.Auth.DISABLED) return json(503, Map.of("error", "The dashboard API is not switched on."));
        if (auth != CbmDashboardApi.Auth.OK) return json(401, Map.of("error", "Missing or wrong X-API-Key."));
        try { return json(200, body.apply(geography.verify(apiKey))); }
        catch (DashboardGeography.Denied e) {
            return json(403, Map.of("error","Geographic access denied."));
        } catch (DashboardGeography.Unconfigured e) {
            return json(503, Map.of("error","Geographic access is not configured."));
        } catch (CbmDashboardApi.BadRequestException e) { return json(400, Map.of("error", e.getMessage())); }
        catch (CbmDashboardExtensionService.LimitException e) { return json(413, Map.of("error", e.getMessage())); }
        catch (RuntimeException e) { return json(500, Map.of("error", "The data could not be read.")); }
    }
    private static ResponseEntity<Map<String, Object>> json(int status, Map<String, Object> body) {
        return ResponseEntity.status(status).header("Cache-Control", "no-store").header("X-Content-Type-Options", "nosniff").body(body);
    }
}
