-- Every service has its own schema and can see nothing else.
create role orders_app login password 'local';
create role payments_app login password 'local';
create role shipping_app login password 'local';
create role bank_app login password 'local';
-- Unstuck looks with this role. The database itself refuses every change.
create role looker login password 'local';
alter role looker set default_transaction_read_only = on;
alter role looker set statement_timeout = '3s';
grant pg_monitor to looker;
-- PostgreSQL lets everybody end their own sessions. Nobody here needs that, so only the administrator keeps it.
revoke execute on function pg_terminate_backend(int, bigint), pg_cancel_backend(int) from public;

create schema orders authorization orders_app;
create schema payments authorization payments_app;
create schema shipping authorization shipping_app;
create schema bank authorization bank_app;

create table orders.orders (id text primary key, item text not null, amount int not null, note text,
  state text not null, created_at timestamptz not null default now(), updated_at timestamptz not null default now());
create sequence orders.numbers start 1001;
create table payments.payments (order_id text primary key, amount int not null, card text not null, state text not null,
  attempts int not null default 1, updated_at timestamptz not null default now());
create table shipping.stock (item text primary key, count int not null);
create table shipping.parcels (order_id text primary key, item text not null, state text not null, updated_at timestamptz not null default now());
create table shipping.set_aside (topic text, place bigint, body text, at timestamptz default now());
-- The bank is another company, so Unstuck cannot look in here. It can only ask the bank.
create table bank.charges (ref text primary key, order_id text not null, amount int not null, state text not null, at timestamptz not null default now());

alter table orders.orders owner to orders_app;
alter sequence orders.numbers owner to orders_app;
alter table payments.payments owner to payments_app;
alter table shipping.stock owner to shipping_app;
alter table shipping.parcels owner to shipping_app;
alter table shipping.set_aside owner to shipping_app;
alter table bank.charges owner to bank_app;
grant usage on schema orders, payments, shipping to looker;
grant select on all tables in schema orders, payments, shipping to looker;
