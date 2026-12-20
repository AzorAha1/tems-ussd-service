package com.example.tems.Tems.controller;

import com.example.tems.Tems.client.*;
import com.example.tems.Tems.config.SmsServiceConfig;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.*;
import org.springframework.http.HttpStatus;
import reactor.core.publisher.Mono;
import static org.junit.jupiter.api.Assertions.*;

class CbmSmsClientTest {
    @Test void broadcastUsesAuthenticatedServiceAndDistinguishesSimulations() {
        var config=new SmsServiceConfig();
        config.setSecret("dummy-secret");
        var calls=new AtomicInteger();
        var web=WebClient.builder().baseUrl("https://sms.invalid").exchangeFunction(request->{
            assertEquals("/api/sms/send",request.url().getPath());
            assertEquals("dummy-secret",request.headers().getFirst("X-Service-Secret"));
            var body=switch(calls.incrementAndGet()){
                case 1 -> "{\"success\":true,\"simulated\":true,\"data\":{\"requestId\":\"ref1\",\"status\":\"SUBMITTED_SIMULATED\"}}";
                case 2 -> "{\"success\":true,\"data\":{\"requestId\":\"ref1\",\"status\":\"SUBMITTED\"}}";
                default -> null;
            };
            if(body==null)return Mono.error(new IllegalStateException("test timeout"));
            return Mono.just(ClientResponse.create(HttpStatus.OK).header("Content-Type","application/json").body(body).build());
        }).build();
        var client=new SmsServiceClientImpl(web,config);
        var request=new SmsSendRequest("08055550343","Test","test","ref1","CBM_BROADCAST");
        assertEquals("SIMULATED",client.sendSms(request).message());
        assertEquals("OK",client.sendSms(request).message());
        assertFalse(client.sendSms(request).success());
        assertEquals(3,calls.get());
    }
}
