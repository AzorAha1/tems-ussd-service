package com.example.tems.Tems.service;

import com.example.tems.Tems.cbm.CbmDashboardApi;
import java.util.*;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;

class CbmDashboardExtensionServiceTest {
    private CbmDashboardExtensionService service;
    private JdbcTemplate jdbc;
    @BeforeEach void setup() {
        JdbcDataSource ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
        jdbc = new JdbcTemplate(ds); service = new CbmDashboardExtensionService(ds);
        jdbc.execute("create table cbm_polling_unit (id bigint, state_code varchar, state_name varchar, lga_code varchar, lga_name varchar, ward_code varchar, ward_name varchar, full_code varchar, digits_code varchar, pu_name varchar)");
        jdbc.update("insert into cbm_polling_unit values (1,'01','ABIA STATE','01','Aba North','01','Ward 1','01/01/01/001','010101001','Unit One'),(2,'24','Lagos','01','Ikeja','01','Ward 1','24/01/01/001','240101001','Unit Two')");
        jdbc.execute("create table cbm_election_result_submission (id bigint, reference varchar, election_type varchar, pu_code varchar, state varchar, lga varchar, ward varchar, supervisor_reference varchar, supervisor_name varchar, phone_number varchar, member_check varchar, source varchar, cancelled boolean, registered_voters integer, accredited_voters integer, votes_cast integer, valid_votes integer, rejected_votes integer, party_votes varchar, other_votes integer, flags varchar, status varchar, created_at timestamp)");
        jdbc.update("insert into cbm_election_result_submission values (1,'RES1','PRESIDENTIAL','01/01/01/001','Abia','Aba North','Ward 1','SUP1','Person','08055550343','CONFIRMED','SUPERVISOR',false,500,300,290,280,10,'APC=280',0,'','NEW',timestamp '2026-12-08 13:00:00'),(2,'RES2','PRESIDENTIAL','01/01/01/001','Abia','Aba North','Ward 1','SUP2','Person Two','08055550344','CONFIRMED','SUPERVISOR',false,500,300,290,280,10,'APC=270',0,'PARTIES!=VALID','FLAGGED',timestamp '2026-12-08 14:00:00')");
    }
    @Test @SuppressWarnings("unchecked") void geographyScopesByParentAndPreservesLeadingZeros() {
        assertEquals("Abia", ((java.util.List<java.util.Map<String,Object>>) service.geography("states", Map.of()).get("items")).get(0).get("filterValue"));
        var out = service.geography("lgas", Map.of("stateCode","01"));
        var items = (List<Map<String,Object>>) out.get("items");
        assertEquals(1, items.size()); assertEquals("01", items.get(0).get("code"));
        assertEquals("Aba North", items.get(0).get("filterValue"));
        assertEquals("UNVERIFIED", ((Map<?,?>) out.get("dataset")).get("status"));
        assertThrows(CbmDashboardApi.BadRequestException.class, () -> service.geography("wards", Map.of("stateCode","01")));
        assertThrows(CbmDashboardApi.BadRequestException.class, () -> service.geography("lgas", Map.of("stateCode","01' or 1=1")));
    }
    @Test @SuppressWarnings("unchecked") void registerFiltersNamesAndCodesWithoutInterpolatingValues() {
        var out = service.pollingUnits(Map.of("stateCode","01","puCode","010101001"));
        assertEquals(1L, out.get("total"));
        assertEquals("Unit One", ((List<Map<String,Object>>)out.get("items")).get(0).get("name"));
        assertEquals(0L, service.pollingUnits(Map.of("state","' OR 1=1 --")).get("total"));
        jdbc.update("delete from cbm_polling_unit");
        assertEquals("EMPTY", ((Map<?,?>)service.geography("states",Map.of()).get("dataset")).get("status"));
    }
    @Test @SuppressWarnings("unchecked") void groupedCountsKeepDuplicateSupervisorsButDistinctUnits() {
        var out = service.submissionCounts(Map.of("resource","results","groupBy","state","state","abia"));
        assertEquals(2L,out.get("total"));
        var group = ((List<Map<String,Object>>)out.get("groups")).get(0);
        assertEquals(2L,group.get("submitted")); assertEquals(1L,group.get("flagged"));
        assertEquals(1L,group.get("pollingUnitsReporting"));
        assertEquals(1L,service.submissionCounts(Map.of("flagged","false")).get("total"));
        assertThrows(CbmDashboardApi.BadRequestException.class, () -> service.submissionCounts(Map.of("groupBy","state;delete")));
    }
    @Test @SuppressWarnings("unchecked") void snapshotHasStableOrderCompleteRowsAndMaskedPhones() {
        var out = service.snapshot("results",Map.of("size","1","page","99"),false);
        assertEquals("single-statement-snapshot",out.get("consistency")); assertEquals(2,out.get("total"));
        var rows = (List<Map<String,Object>>)out.get("items");
        assertEquals("RES2",rows.get(0).get("reference")); assertEquals("0805****344",rows.get(0).get("supervisorPhone"));
        assertEquals("SUPERVISOR",rows.get(0).get("source")); assertNotNull(out.get("snapshotId"));
        assertThrows(CbmDashboardApi.BadRequestException.class, () -> service.snapshot("private_table",Map.of(),false));
        List<Object[]> extra = new ArrayList<>();
        for (long id = 3; id <= 2003; id++) extra.add(new Object[]{id, "EXTRA-" + id});
        jdbc.batchUpdate("insert into cbm_election_result_submission (id,reference) values (?,?)", extra);
        assertThrows(CbmDashboardExtensionService.LimitException.class, () -> service.snapshot("results",Map.of(),false));
    }
}
