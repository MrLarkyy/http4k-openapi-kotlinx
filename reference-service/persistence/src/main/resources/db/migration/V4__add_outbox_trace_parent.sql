-- The W3C traceparent of the request that stored the event: the relay publishes it later, on another thread.
alter table outbox_event add column trace_parent varchar(55);
