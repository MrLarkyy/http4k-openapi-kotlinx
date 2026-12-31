create table consumed_event (
    consumer    varchar(100) not null,
    event_id    uuid         not null,
    consumed_at timestamptz  not null default now(),
    primary key (consumer, event_id)
);

create table dead_letter (
    topic            varchar(249) not null,
    partition_number integer      not null,
    record_offset    bigint       not null,
    record_key       bytea,
    record_value     bytea,
    reason           text         not null,
    received_at      timestamptz  not null default now(),
    primary key (topic, partition_number, record_offset)
);

create table customer_spend (
    customer_id uuid    not null,
    currency    char(3) not null,
    paid_orders bigint  not null,
    total_minor numeric(38, 0) not null,
    primary key (customer_id, currency)
);
