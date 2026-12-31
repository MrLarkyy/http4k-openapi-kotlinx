-- id is the publishing order. Its sequence must not cache: sessions would then take ids out of commit order.
create table outbox_event (
    id             bigint      generated always as identity primary key,
    event_id       uuid        not null unique,
    aggregate_type text        not null,
    aggregate_id   uuid        not null,
    event_type     text        not null,
    payload        text        not null check (octet_length(payload) <= 65536),
    occurred_at    timestamptz not null,
    published_at   timestamptz
);

create index outbox_event_pending on outbox_event (id) where published_at is null;
