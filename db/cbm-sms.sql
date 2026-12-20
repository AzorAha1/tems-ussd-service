-- Apply to the TEMS database before enabling the broadcast key.
create table if not exists cbm_sms_broadcast (
  id varchar(36) primary key,
  actor varchar(255) not null,
  state varchar(250) not null,
  lga varchar(250) not null,
  ward varchar(250) not null,
  message varchar(612) not null,
  audience varchar(64) not null,
  recipients integer not null,
  created_ms bigint not null,
  confirmed_ms bigint
);
create index if not exists cbm_sms_history on cbm_sms_broadcast(actor,confirmed_ms);
create table if not exists cbm_sms_recipient (
  broadcast_id varchar(36) references cbm_sms_broadcast(id) on delete cascade,
  supervisor_id bigint not null,
  phone_hash varchar(64) not null,
  outcome varchar(16) not null,
  started_ms bigint,
  primary key (broadcast_id, supervisor_id)
);
create index if not exists cbm_sms_pending on cbm_sms_recipient(outcome,broadcast_id,supervisor_id);
