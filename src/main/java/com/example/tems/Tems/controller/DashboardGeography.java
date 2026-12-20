package com.example.tems.Tems.controller;

import com.example.tems.Tems.service.CbmDashboardExtensionService;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.MACVerifier;
import com.nimbusds.jwt.SignedJWT;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** The dashboard signs the assigned area separately from user-supplied search filters. */
@Component
public class DashboardGeography {
    static class Denied extends RuntimeException {}
    static class Unconfigured extends RuntimeException {}
    private final HttpServletRequest request;
    private final String secret;

    public DashboardGeography(HttpServletRequest request, @Value("${CBM_DASHBOARD_GEO_SECRET:}") String secret) {
        this.request = request;
        this.secret = secret.trim();
    }

    Area verify(String apiKey) {
        if (secret.length() < 32 || secret.equals(apiKey.trim())) throw new Unconfigured();
        try {
            var headers = Collections.list(request.getHeaders("X-CBM-Geography"));
            if (headers.size() != 1 || headers.get(0).length() > 4096) throw new Denied();
            var token = SignedJWT.parse(headers.get(0));
            if (!JWSAlgorithm.HS256.equals(token.getHeader().getAlgorithm())
                    || !token.verify(new MACVerifier(secret.getBytes(StandardCharsets.UTF_8)))) throw new Denied();
            var claims = token.getJWTClaimsSet();
            long now = Instant.now().getEpochSecond();
            long issued = claims.getIssueTime().toInstant().getEpochSecond();
            long expires = claims.getExpirationTime().toInstant().getEpochSecond();
            if (!List.of("tems-cbm-geography").equals(claims.getAudience())
                    || issued > now + 5 || expires <= now || expires <= issued || expires - issued > 60) throw new Denied();
            String state = claims.getStringClaim("state"), lga = claims.getStringClaim("lga");
            String expected = lga != null ? "lga" : state != null ? "state" : "national";
            if (!expected.equals(claims.getStringClaim("area")) || (lga != null && state == null)) throw new Denied();
            for (String value : new String[]{state,lga}) {
                if (value != null && (value.isBlank() || !value.equals(value.trim()) || value.length() > 250)) throw new Denied();
            }
            return new Area(state,lga);
        } catch (Exception invalid) {
            throw new Denied();
        }
    }

    record Area(String state, String lga) {
        void requireNational() {
            if (state != null) throw new Denied();
        }

        private static void enforce(Map<String,String> filters, String key, String assigned) {
            if (assigned == null) return;
            String requested = filters.put(key,assigned);
            if (requested != null && !assigned.equalsIgnoreCase(requested.trim())) throw new Denied();
        }

        Map<String,String> submissions(Map<String,String> params) {
            if (state == null) return params;
            var scoped = new HashMap<>(params);
            enforce(scoped,"state",state);
            enforce(scoped,"lga",lga);
            return scoped;
        }

        // Resolve canonical USSD names against the register, which can use different display names.
        private static String resolve(CbmDashboardExtensionService service, String level,
                                      Map<String,String> parent, String assigned) {
            var choices = (List<?>) service.geography(level,parent).get("items");
            var codes = new HashSet<String>();
            for (Object item : choices) {
                var row = (Map<?,?>) item;
                if (assigned.equals(row.get("filterValue"))) codes.add((String) row.get("code"));
            }
            if (codes.size() != 1 || codes.contains(null)) throw new Denied();
            return codes.iterator().next();
        }

        Map<String,String> codes(CbmDashboardExtensionService service, Map<String,String> params, boolean includeLga) {
            if (state == null) return params;
            var scoped = new HashMap<>(params);
            String stateCode = resolve(service,"states",Map.of(),state);
            enforce(scoped,"stateCode",stateCode);
            if (includeLga && lga != null)
                enforce(scoped,"lgaCode",resolve(service,"lgas",Map.of("stateCode",stateCode),lga));
            return scoped;
        }

        Map<String,Object> lookup(CbmDashboardExtensionService service, String level, Map<String,String> params) {
            if (state == null) return service.geography(level,params);
            var filters = level.equals("states") ? params : codes(service,params,level.equals("wards"));
            var result = service.geography(level,filters);
            String assigned = level.equals("states") ? state : level.equals("lgas") ? lga : null;
            if (assigned == null) return result;
            var limited = new HashMap<>(result);
            limited.put("items", ((List<?>)result.get("items")).stream()
                .filter(item -> assigned.equals(((Map<?,?>)item).get("filterValue"))).toList());
            return limited;
        }
    }
}
