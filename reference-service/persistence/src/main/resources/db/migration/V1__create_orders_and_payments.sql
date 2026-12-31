create table orders (
    id          uuid        primary key,
    customer_id uuid        not null,
    status      text        not null check (status in ('PLACED', 'PAID', 'CANCELLED')),
    currency    char(3)     not null
);

create table order_line (
    order_id         uuid        not null references orders (id),
    position         integer     not null check (position >= 0),
    sku              varchar(64) not null,
    quantity         integer     not null check (quantity > 0),
    unit_price_minor bigint      not null check (unit_price_minor >= 0),
    primary key (order_id, position)
);

-- An order of free articles has a total of zero, so a payment may be zero too.
create table payment (
    id           uuid        primary key,
    order_id     uuid        not null unique references orders (id),
    amount_minor bigint      not null check (amount_minor >= 0),
    currency     char(3)     not null,
    captured_at  timestamptz not null
);
