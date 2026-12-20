package com.example.tems.Tems.controller;

import com.example.tems.Tems.cbm.CbmDashboardApi;
import com.example.tems.Tems.config.SmsServiceConfig;
import com.example.tems.Tems.service.CbmSmsBroadcast;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.*;

@RestController
@EnableScheduling
@RequestMapping("/api/v1/cbm/election/sms")
public class CbmSmsController {
    private final CbmSmsBroadcast service;
    private final DashboardGeography geography;
    private final SmsServiceConfig sms;
    private final String apiKey;
    private final String broadcastKey;

    public CbmSmsController(CbmSmsBroadcast service,DashboardGeography geography,SmsServiceConfig sms,
            @Value("${cbm.dashboard.api-key:}") String apiKey,
            @Value("${CBM_SMS_BROADCAST_KEY:}") String broadcastKey) {
        this.service=service;
        this.geography=geography;
        this.sms=sms;
        this.apiKey=apiKey.trim();
        this.broadcastKey=broadcastKey.trim();
    }

    private boolean enabled() {
        return broadcastKey.length()>=32 && !broadcastKey.equals(apiKey) && sms.getSecret()!=null
            && !sms.getSecret().isBlank() && sms.getBaseUrl()!=null && sms.getBaseUrl().startsWith("https://");
    }

    @Scheduled(fixedDelay=2000)
    public void processQueue() {
        if(enabled()) service.dispatch();
    }

    private ResponseEntity<?> response(int status,Object data) {
        return ResponseEntity.status(status).header("Cache-Control","no-store").body(data);
    }

    @PostMapping("/{action}")
    public ResponseEntity<?> handle(@PathVariable String action,
            @RequestHeader(value="X-API-Key",required=false) String key,
            @RequestHeader(value="X-CBM-Broadcast-Key",required=false) String credential,
            @RequestBody Map<String,String> data) {
        if(!enabled()) return response(503,Map.of("error","Broadcasts unavailable"));
        if(CbmDashboardApi.authorize(apiKey,key)!=CbmDashboardApi.Auth.OK ||
                CbmDashboardApi.authorize(broadcastKey,credential)!=CbmDashboardApi.Auth.OK)
            return response(401,Map.of("error","Invalid credentials"));
        try {
            var area=geography.verify(apiKey);
            String actor=data.get("actor");
            if(actor==null || actor.isBlank() || actor.length()>255 || data.values().stream().anyMatch(java.util.Objects::isNull))
                throw new IllegalArgumentException();
            return switch(action) {
                case "preview" -> response(200,service.preview(actor,area.submissions(data)));
                case "send" -> {
                    service.confirm(actor,data.get("id"),area.submissions(data));
                    yield response(200,Map.of("queued",true));
                }
                case "history" -> response(200,service.history(actor,area.submissions(Map.of())));
                default -> response(404,Map.of("error","Unknown action"));
            };
        } catch(DashboardGeography.Denied e) { return response(403,Map.of("error","Area denied")); }
        catch(CbmSmsBroadcast.Changed e) { return response(409,Map.of("error","Review audience again")); }
        catch(IllegalArgumentException e) { return response(400,Map.of("error","Invalid broadcast")); }
        catch(RuntimeException e) { return response(503,Map.of("error","Broadcasts unavailable")); }
    }
}
