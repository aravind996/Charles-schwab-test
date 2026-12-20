create table if not exists links(code varchar(32) primary key, target varchar(2048) not null, deadline bigint not null);
create table if not exists clicks(event_id varchar(36) primary key, code varchar(32) not null);
create index if not exists by_code on clicks(code);
create table if not exists pending(event_id varchar(36) primary key, code varchar(32) not null);
