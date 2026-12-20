package com.example.tems.Tems.controller;
import com.example.tems.Tems.service.CbmDashboardExtensionService;
import java.util.Map;
import java.lang.reflect.Field;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class CbmDashboardExtensionControllerTest {
    @Test void everyExtensionRequiresTheServiceKey() throws Exception {
        var service = mock(CbmDashboardExtensionService.class);
        var controller = new CbmDashboardExtensionController(service, DashboardGeographyTest.national());
        assertEquals(503,controller.geography("states",Map.of(),null).getStatusCode().value());
        Field field = controller.getClass().getDeclaredField("apiKey"); field.setAccessible(true);
        field.set(controller,"0123456789abcdef0123456789abcdef");
        assertEquals(401,controller.geography("states",Map.of(),null).getStatusCode().value());
        assertEquals(401,controller.pollingUnits(Map.of(),"wrong").getStatusCode().value());
        assertEquals(401,controller.counts(Map.of(),"wrong").getStatusCode().value());
        assertEquals(401,controller.snapshot(Map.of(),"wrong").getStatusCode().value());
        verifyNoInteractions(service);
        when(service.geography("states",Map.of())).thenReturn(Map.of("items",java.util.List.of()));
        var response = controller.geography("states",Map.of(),"0123456789abcdef0123456789abcdef");
        assertEquals(200,response.getStatusCode().value()); assertEquals("no-store",response.getHeaders().getFirst("Cache-Control"));
    }
}
