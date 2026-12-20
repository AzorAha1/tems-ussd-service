package com.example.tems.Tems.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import com.example.tems.Tems.cbm.CbmDashboardApi;
import com.example.tems.Tems.cbm.CbmDashboardStore;

/** The dashboard endpoints: who is let in, what status each outcome gets, and that the store is only reached after the key. */
class CbmDashboardControllerTest {
    private static final String KEY = "0123456789abcdef0123456789abcdef";

    /** A store that remembers how it was called and can be told to fail. */
    private static final class FakeStore implements CbmDashboardStore {
        final List<String> calls = new ArrayList<>();
        Map<String, String> lastRequest;
        boolean lastShowPhone;
        RuntimeException failWith;

        private Map<String, Object> answer(String name) {
            calls.add(name);
            if (failWith != null) throw failWith;
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("from", name);
            return body;
        }

        @Override public Map<String, Object> observations(Map<String, String> request, boolean showPhone) {
            lastRequest = request; lastShowPhone = showPhone; return answer("observations");
        }
        @Override public Map<String, Object> reports(Map<String, String> request, boolean showPhone) {
            lastRequest = request; lastShowPhone = showPhone; return answer("reports");
        }
        @Override public Map<String, Object> results(Map<String, String> request, boolean showPhone) {
            lastRequest = request; lastShowPhone = showPhone; return answer("results");
        }
        @Override public Map<String, Object> summary() { return answer("summary"); }
    }

    private final FakeStore store = new FakeStore();
    private final CbmDashboardController controller = new CbmDashboardController(store, DashboardGeographyTest.national());

    private static void set(Object target, String field, Object value) throws Exception {
        Field f = target.getClass().getDeclaredField(field);
        f.setAccessible(true);
        f.set(target, value);
    }

    private static int status(ResponseEntity<Map<String, Object>> response) {
        return response.getStatusCode().value();
    }

    /** Each endpoint as a call that takes the key header (null = none sent). */
    private Map<String, Function<String, ResponseEntity<Map<String, Object>>>> endpoints() {
        Map<String, Function<String, ResponseEntity<Map<String, Object>>>> all = new LinkedHashMap<>();
        all.put("observations", key -> controller.observations(new HashMap<>(), key, null));
        all.put("reports", key -> controller.reports(new HashMap<>(), key, null));
        all.put("results", key -> controller.results(new HashMap<>(), key, null));
        all.put("summary", key -> controller.summary(key, null));
        all.put("meta", key -> controller.meta(key, null));
        return all;
    }

    @Test void withNoKeyConfiguredEveryEndpointIsOffAndNothingIsRead() throws Exception {
        for (Map.Entry<String, Function<String, ResponseEntity<Map<String, Object>>>> e : endpoints().entrySet()) {
            ResponseEntity<Map<String, Object>> r = e.getValue().apply(KEY);
            assertEquals(503, status(r), e.getKey());
            assertEquals("The dashboard API is not switched on.", r.getBody().get("error"));
        }
        set(controller, "apiKey", "too-short");
        for (Map.Entry<String, Function<String, ResponseEntity<Map<String, Object>>>> e : endpoints().entrySet()) {
            assertEquals(503, status(e.getValue().apply("too-short")), e.getKey());
        }
        assertTrue(store.calls.isEmpty(), "" + store.calls);
    }

    @Test void aMissingOrWrongKeyGets401AndNothingIsRead() throws Exception {
        set(controller, "apiKey", KEY);
        for (Map.Entry<String, Function<String, ResponseEntity<Map<String, Object>>>> e : endpoints().entrySet()) {
            for (String sent : new String[] {null, "", "wrong", KEY.toUpperCase(), KEY + "x"}) {
                ResponseEntity<Map<String, Object>> r = e.getValue().apply(sent);
                assertEquals(401, status(r), e.getKey() + " with " + sent);
                assertEquals("Missing or wrong X-API-Key.", r.getBody().get("error"));
                assertFalse(r.getBody().containsKey("items"));
            }
        }
        assertTrue(store.calls.isEmpty(), "" + store.calls);
    }

    @Test void theRightKeyGetsTheDataWithNoCacheHeaders() throws Exception {
        set(controller, "apiKey", KEY);
        for (Map.Entry<String, Function<String, ResponseEntity<Map<String, Object>>>> e : endpoints().entrySet()) {
            ResponseEntity<Map<String, Object>> r = e.getValue().apply(KEY);
            assertEquals(200, status(r), e.getKey());
            assertEquals("no-store", r.getHeaders().getFirst("Cache-Control"));
            assertEquals("nosniff", r.getHeaders().getFirst("X-Content-Type-Options"));
            assertNotNull(r.getBody());
        }
        assertEquals(List.of("observations", "reports", "results", "summary"), store.calls);
    }

    @Test void eachEndpointReadsItsOwnList() throws Exception {
        set(controller, "apiKey", KEY);
        assertEquals("observations", controller.observations(new HashMap<>(), KEY, null).getBody().get("from"));
        assertEquals("reports", controller.reports(new HashMap<>(), KEY, null).getBody().get("from"));
        assertEquals("results", controller.results(new HashMap<>(), KEY, null).getBody().get("from"));
        assertEquals("summary", controller.summary(KEY, null).getBody().get("from"));
    }

    @Test void theListsOfTheUssdMenusComeStraightFromTheFlow() throws Exception {
        set(controller, "apiKey", KEY);
        ResponseEntity<Map<String, Object>> r = controller.meta(KEY, null);
        assertEquals(CbmDashboardApi.meta(), r.getBody());
        assertTrue(r.getBody().containsKey("observationTypes"));
        assertTrue(store.calls.isEmpty());
    }

    @Test void theFiltersAreHandedOnAsSentAndPhonesAreMaskedByDefault() throws Exception {
        set(controller, "apiKey", KEY);
        Map<String, String> params = new HashMap<>();
        params.put("state", "Abia");
        params.put("page", "2");
        controller.results(params, KEY, null);
        assertEquals(params, store.lastRequest);
        assertFalse(store.lastShowPhone);
    }

    @Test void observationsAndReportsAlsoGetTheFiltersAsSent() throws Exception {
        set(controller, "apiKey", KEY);
        Map<String, String> params = new HashMap<>();
        params.put("puCode", "01/01/01/001");
        params.put("type", "BVAS Fault");
        controller.observations(params, KEY, null);
        assertEquals(params, store.lastRequest);
        store.lastRequest = null;
        controller.reports(params, KEY, null);
        assertEquals(params, store.lastRequest);
    }

    @Test void fullPhoneNumbersAreOnlyPassedOnWhenSwitchedOn() throws Exception {
        set(controller, "apiKey", KEY);
        set(controller, "showPhone", true);
        controller.observations(new HashMap<>(), KEY, null);
        assertTrue(store.lastShowPhone);
        controller.reports(new HashMap<>(), KEY, null);
        assertTrue(store.lastShowPhone);
        controller.results(new HashMap<>(), KEY, null);
        assertTrue(store.lastShowPhone);
    }

    @Test void aBadRequestIsAnswered400WithTheReason() throws Exception {
        set(controller, "apiKey", KEY);
        store.failWith = new CbmDashboardApi.BadRequestException("page must be a whole number.");
        ResponseEntity<Map<String, Object>> r = controller.observations(new HashMap<>(), KEY, null);
        assertEquals(400, status(r));
        assertEquals("page must be a whole number.", r.getBody().get("error"));
        assertEquals("no-store", r.getHeaders().getFirst("Cache-Control"));
    }

    @Test void aDatabaseFailureIsAnswered500WithoutShowingTheCause() throws Exception {
        set(controller, "apiKey", KEY);
        store.failWith = new IllegalStateException("password authentication failed for user postgres at 10.0.0.5");
        ResponseEntity<Map<String, Object>> r = controller.results(new HashMap<>(), KEY, null);
        assertEquals(500, status(r));
        assertEquals("The data could not be read.", r.getBody().get("error"));
        assertFalse(String.valueOf(r.getBody()).contains("password"));
        assertFalse(String.valueOf(r.getBody()).contains("10.0.0.5"));
    }
}
