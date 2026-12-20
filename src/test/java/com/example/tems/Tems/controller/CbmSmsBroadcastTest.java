package com.example.tems.Tems.controller;

import com.example.tems.Tems.client.*;
import com.example.tems.Tems.config.SmsServiceConfig;
import com.example.tems.Tems.service.CbmSmsBroadcast;
import java.util.*;
import java.nio.file.*;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;

class CbmSmsBroadcastTest {
    JdbcTemplate db;
    CbmSmsBroadcast service;
    List<SmsSendRequest> sent=new ArrayList<>();
    String actor="operator";
    String key="test-service-api-key-123456789012345678";
    String credential="test-broadcast-key-123456789012345678";
    Map<String,String> draft=Map.of("actor",actor,"state","Lagos","lga","Ikeja","ward","Ward 1","message","Test only");

    @BeforeEach void setup() throws Exception {
        var ds=new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
        db=new JdbcTemplate(ds);
        db.execute(Files.readString(Path.of("db/cbm-sms.sql")));
        db.execute("create table cbm_election_supervisor (id bigint,phone_number varchar,status varchar,state varchar,lga varchar,ward varchar)");
        db.execute("""
            insert into cbm_election_supervisor values
            (1,'08055550343','AUTHORISED','Lagos','Ikeja','Ward 1'),
            (2,'08055550344','PENDING','Lagos','Ikeja','Ward 1'),
            (3,'08055550345','AUTHORISED','Lagos','Ikeja','Ward 2'),
            (4,'08055550346','AUTHORISED','Abia','Aba North','Ward 1'),
            (5,'+2348055550343','AUTHORISED','Lagos','Ikeja','Ward 1'),
            (6,'08055550347','REJECTED','Lagos','Ikeja','Ward 1'),
            (7,'08055550348','AUTHORISED','Lagos','Other','Ward 1')
            """);
        service=new CbmSmsBroadcast(db,req->{
            sent.add(req);
            return new SmsSendResponse(true,200,"SIMULATED",null,req.refId());
        });
    }

    @Test void previewAndConfirmOnce() {
        assertEquals(3,service.preview(actor,Map.of("state","Lagos","message","test")).recipients());
        assertEquals(2,service.preview(actor,Map.of("state","Lagos","lga","Ikeja","message","test")).recipients());
        var preview=service.preview(actor,draft);
        assertEquals(1,preview.recipients());
        service.dispatch();
        assertTrue(sent.isEmpty());
        assertThrows(CbmSmsBroadcast.Changed.class,()->service.confirm("other",preview.id(),draft));
        assertThrows(CbmSmsBroadcast.Changed.class,()->service.confirm(actor,preview.id(),Map.of("state","Abia")));
        service.confirm(actor,preview.id(),draft);
        service.confirm(actor,preview.id(),draft);
        service.dispatch();
        service.dispatch();
        assertEquals(1,sent.size());
        assertEquals("08055550343",sent.get(0).phone());
        assertEquals(1,service.history(actor,draft).get(0).simulated());
        assertTrue(service.history(actor,Map.of("state","Abia")).isEmpty());
    }

    @Test void changesBeforeAndAfterConfirmation() {
        var preview=service.preview(actor,draft);
        db.update("update cbm_election_supervisor set status='AUTHORISED' where id=2");
        assertThrows(CbmSmsBroadcast.Changed.class,()->service.confirm(actor,preview.id(),draft));
        var second=service.preview(actor,draft);
        service.confirm(actor,second.id(),draft);
        db.update("update cbm_election_supervisor set status='REJECTED' where id=2");
        db.update("update cbm_election_supervisor set ward='Elsewhere' where id=1");
        service.dispatch();
        assertTrue(sent.isEmpty());
        assertEquals(2,service.history(actor,draft).get(0).skipped());
    }

    @Test void requiresSeparateKeyAndAssignedArea() {
        var config=new SmsServiceConfig();
        config.setBaseUrl("https://sms.invalid");
        config.setSecret("test");
        var controller=new CbmSmsController(service,DashboardGeographyTest.guard("lga","Lagos","Ikeja",0),config,key,credential);
        assertEquals(401,controller.handle("preview",key,null,draft).getStatusCode().value());
        assertEquals(403,controller.handle("preview",key,credential,Map.of("actor",actor,"state","Abia")).getStatusCode().value());
        assertEquals(200,controller.handle("preview",key,credential,draft).getStatusCode().value());
    }
}
