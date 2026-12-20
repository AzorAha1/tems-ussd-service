package com.example.tems.Tems.service;

import com.example.tems.Tems.client.SmsSendRequest;
import com.example.tems.Tems.client.SmsServiceClient;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

@Service
public class CbmSmsBroadcast {
    private final JdbcTemplate db;
    private final SmsServiceClient sms;

    public CbmSmsBroadcast(JdbcTemplate db, SmsServiceClient sms) {
        this.db = db;
        this.sms = sms;
    }

    public static class Changed extends RuntimeException {}
    private record Target(long id, String phone) {}
    public record Review(String id, int recipients, String state, String lga, String ward, String message) {}
    public record Progress(String id, String state, String lga, String ward, long confirmed,
                           int recipients, int pending, int submitted, int simulated, int failed, int unknown, int skipped) {}

    private static String digest(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }

    private static String phone(String raw) {
        if (raw == null) return "";
        String number = raw.trim().replaceFirst("^\\+?234", "0");
        return number.matches("0[789][0-9]{9}") ? number : "";
    }

    private List<Target> targets(String state, String lga, String ward) {
        var rows = db.query("""
            select id, phone_number from cbm_election_supervisor
            where status='AUTHORISED' and lower(state)=lower(?)
              and (?='' or lower(lga)=lower(?)) and (?='' or lower(ward)=lower(?))
            order by id
            """, (rs,i) -> new Target(rs.getLong(1),phone(rs.getString(2))),state,lga,lga,ward,ward);
        var seen = new HashSet<String>();
        return rows.stream().filter(t -> !t.phone.isEmpty() && seen.add(t.phone)).toList();
    }

    private static String fingerprint(List<Target> targets) {
        var entries = new StringBuilder();
        for (var t : targets) entries.append(t.id).append(':').append(t.phone).append(';');
        return digest(entries.toString());
    }

    public Review preview(String actor, Map<String,String> data) {
        String state=data.getOrDefault("state","").trim(), lga=data.getOrDefault("lga","").trim();
        String ward=data.getOrDefault("ward","").trim(), message=data.getOrDefault("message","").strip();
        if (state.isBlank() || (lga.isBlank() && !ward.isBlank()) || message.isBlank()
                || state.length()>250 || lga.length()>250 || ward.length()>250 || message.length()>612)
            throw new IllegalArgumentException();
        var targets=targets(state,lga,ward);
        String id=UUID.randomUUID().toString();
        if (!targets.isEmpty()) db.update("""
            insert into cbm_sms_broadcast(id,actor,state,lga,ward,message,audience,recipients,created_ms)
            values (?,?,?,?,?,?,?,?,?)
            """,id,actor,state,lga,ward,message,fingerprint(targets),targets.size(),System.currentTimeMillis());
        return new Review(id,targets.size(),state,lga,ward,message);
    }

    @Transactional
    public void confirm(String actor,String id,Map<String,String> limits) {
        var rows=db.queryForList("""
            select * from cbm_sms_broadcast where id=? and actor=? and lower(state)=lower(?)
              and (?='' or lower(lga)=lower(?)) for update
            """,id,actor,limits.getOrDefault("state",""),limits.getOrDefault("lga",""),limits.getOrDefault("lga",""));
        if(rows.size()!=1) throw new Changed();
        var draft=rows.get(0);
        if(draft.get("confirmed_ms")!=null) return;
        if(System.currentTimeMillis()-((Number)draft.get("created_ms")).longValue()>600_000) throw new Changed();
        var targets=targets((String)draft.get("state"),(String)draft.get("lga"),(String)draft.get("ward"));
        if(!fingerprint(targets).equals(draft.get("audience"))) throw new Changed();
        db.batchUpdate("""
            insert into cbm_sms_recipient(broadcast_id,supervisor_id,phone_hash,outcome) values (?,?,?,'pending')
            """,targets,500,(ps,t)->{
                ps.setString(1,id);
                ps.setLong(2,t.id);
                ps.setString(3,digest(id+":"+t.phone));
            });
        db.update("update cbm_sms_broadcast set confirmed_ms=? where id=?",System.currentTimeMillis(),id);
    }

    public List<Progress> history(String actor,Map<String,String> scope) {
        String state=scope.getOrDefault("state",""), lga=scope.getOrDefault("lga","");
        return db.query("""
            select b.id,b.state,b.lga,b.ward,b.confirmed_ms,b.recipients,
              sum(case when outcome in ('pending','sending') then 1 else 0 end) pending,
              sum(case when outcome='submitted' then 1 else 0 end) submitted,
              sum(case when outcome='simulated' then 1 else 0 end) simulated,
              sum(case when outcome='failed' then 1 else 0 end) failed,
              sum(case when outcome='unknown' then 1 else 0 end) uncertain,
              sum(case when outcome='skipped' then 1 else 0 end) skipped
            from (select * from cbm_sms_broadcast where actor=? and confirmed_ms is not null
              and (?='' or lower(state)=lower(?)) and (?='' or lower(lga)=lower(?))
              order by confirmed_ms desc limit 10) b
            join cbm_sms_recipient r on b.id=r.broadcast_id
            group by b.id,b.state,b.lga,b.ward,b.confirmed_ms,b.recipients order by b.confirmed_ms desc
            """,(r,i)->new Progress(r.getString(1),r.getString(2),r.getString(3),r.getString(4),
                r.getLong(5),r.getInt(6),r.getInt(7),r.getInt(8),r.getInt(9),r.getInt(10),r.getInt(11),r.getInt(12)),
                actor,state,state,lga,lga);
    }

    // Commit the claim before network I/O. Never replay uncertain provider submissions.
    public void dispatch() {
        long now=System.currentTimeMillis();
        db.update("delete from cbm_sms_broadcast where confirmed_ms is null and created_ms<?",now-600_000);
        db.update("update cbm_sms_recipient set outcome='unknown' where outcome='sending' and started_ms<?",now-180_000);
        var pending=db.queryForList("""
            select broadcast_id,supervisor_id from cbm_sms_recipient where outcome='pending'
            order by broadcast_id,supervisor_id limit 25
            """);
        for(var item:pending) {
            String id=(String)item.get("broadcast_id");
            long supervisor=((Number)item.get("supervisor_id")).longValue();
            if(db.update("""
                update cbm_sms_recipient set outcome='sending',started_ms=?
                where broadcast_id=? and supervisor_id=? and outcome='pending'
                """,System.currentTimeMillis(),id,supervisor)!=1) continue;
            String outcome;
            try {outcome=send(id,supervisor);}
            catch(RuntimeException e) {outcome="unknown";}
            db.update("update cbm_sms_recipient set outcome=? where broadcast_id=? and supervisor_id=?",outcome,id,supervisor);
        }
    }

    private String send(String id,long supervisor) {
        var rows=db.queryForList("""
            select s.phone_number,r.phone_hash,b.message from cbm_sms_recipient r
            join cbm_sms_broadcast b on b.id=r.broadcast_id
            join cbm_election_supervisor s on s.id=r.supervisor_id
            where r.broadcast_id=? and r.supervisor_id=? and s.status='AUTHORISED'
              and lower(s.state)=lower(b.state) and (b.lga='' or lower(s.lga)=lower(b.lga))
              and (b.ward='' or lower(s.ward)=lower(b.ward))
            """,id,supervisor);
        if(rows.isEmpty()) return "skipped";
        var row=rows.get(0);
        String number=phone((String)row.get("phone_number"));
        if(!digest(id+":"+number).equals(row.get("phone_hash"))) return "skipped";
        var result=sms.sendSms(new SmsSendRequest(number,(String)row.get("message"),id,id+"-"+supervisor,"CBM_BROADCAST"));
        if(result.success()) return "SIMULATED".equals(result.message()) ? "simulated" : "submitted";
        return result.statusCode()>=400 && result.statusCode()<500 ? "failed" : "unknown";
    }
}
