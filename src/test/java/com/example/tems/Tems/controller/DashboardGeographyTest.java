package com.example.tems.Tems.controller;

import com.example.tems.Tems.cbm.CbmDashboardStore;
import com.example.tems.Tems.service.CbmDashboardExtensionService;
import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DashboardGeographyTest {
    static final String SECRET="test-only-scope-secret-12345678901234567890";
    static final String KEY="test-only-service-key-012345678901";
    static DashboardGeography national() { return guard("national",null,null,0); }

    static DashboardGeography guard(String area,String state,String lga,int offset) {
        try {
            var now=Instant.now().plusSeconds(offset);
            var claims=new JWTClaimsSet.Builder().audience("tems-cbm-geography")
                .claim("area",area).claim("state",state).claim("lga",lga)
                .issueTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(60))).build();
            var jwt=new SignedJWT(new JWSHeader(JWSAlgorithm.HS256),claims);
            jwt.sign(new MACSigner(SECRET));
            var request=new MockHttpServletRequest();
            request.addHeader("X-CBM-Geography",jwt.serialize());
            return new DashboardGeography(request,SECRET);
        } catch(Exception e) { throw new AssertionError(e); }
    }

    @Test void scopeIsRequiredEvenWithServiceKey() {
        var store=mock(CbmDashboardStore.class);
        var request=new MockHttpServletRequest();
        var controller=new CbmDashboardController(store,new DashboardGeography(request,SECRET));
        ReflectionTestUtils.setField(controller,"apiKey",KEY);
        assertEquals(403,controller.results(Map.of(),KEY,request).getStatusCode().value());
        request.addHeader("X-CBM-Geography","invalid");
        assertEquals(403,controller.results(Map.of(),KEY,request).getStatusCode().value());
        verifyNoInteractions(store);
        assertThrows(DashboardGeography.Denied.class,()->guard("national",null,null,-120).verify(KEY));
        assertThrows(DashboardGeography.Denied.class,()->guard("state",null,null,0).verify(KEY));
        assertThrows(DashboardGeography.Unconfigured.class,()->new DashboardGeography(request,"").verify(KEY));
    }

    @Test void lgaScopeIsMandatoryBeforeStoreReads() {
        var store=mock(CbmDashboardStore.class);
        var controller=new CbmDashboardController(store,guard("lga","Lagos","Ikeja",0));
        ReflectionTestUtils.setField(controller,"apiKey",KEY);
        assertEquals(403,controller.summary(KEY,null).getStatusCode().value());
        assertEquals(403,controller.reports(Map.of("lga","Another"),KEY,null).getStatusCode().value());
        assertEquals(403,controller.results(Map.of("state","Abia"),KEY,null).getStatusCode().value());
        verifyNoInteractions(store);
        controller.observations(Map.of("page","1"),KEY,null);
        verify(store).observations(Map.of("state","Lagos","lga","Ikeja","page","1"),false);
        assertEquals(Map.of("state","Lagos","lga","Other"),guard("state","Lagos",null,0)
            .verify(KEY).submissions(Map.of("lga","Other")));
    }

    @Test void extensionReadsRespectNamesAndParentCodes() {
        var service=mock(CbmDashboardExtensionService.class);
        var controller=new CbmDashboardExtensionController(service,guard("lga","Lagos","Ikeja",0));
        ReflectionTestUtils.setField(controller,"apiKey",KEY);
        when(service.geography("states",Map.of())).thenReturn(Map.of("items",List.of(
            Map.of("code","24","filterValue","Lagos"),Map.of("code","01","filterValue","Abia"))));
        when(service.geography("lgas",Map.of("stateCode","24"))).thenReturn(Map.of("items",List.of(
            Map.of("code","11","filterValue","Ikeja"),Map.of("code","02","filterValue","Other"))));
        assertEquals(403,controller.geography("lgas",Map.of("stateCode","01"),KEY).getStatusCode().value());
        assertEquals(403,controller.geography("wards",Map.of("stateCode","24","lgaCode","02"),KEY).getStatusCode().value());
        assertEquals(403,controller.pollingUnits(Map.of("lgaCode","02"),KEY).getStatusCode().value());
        assertEquals(List.of(Map.of("code","11","filterValue","Ikeja")),
            controller.geography("lgas",Map.of("stateCode","24"),KEY).getBody().get("items"));
        controller.pollingUnits(Map.of(),KEY);
        verify(service).pollingUnits(Map.of("stateCode","24","lgaCode","11"));
        controller.counts(Map.of(),KEY);
        controller.snapshot(Map.of(),KEY);
        var names=Map.of("state","Lagos","lga","Ikeja");
        verify(service).submissionCounts(names);
        verify(service).snapshot("results",names,false);
    }
}
