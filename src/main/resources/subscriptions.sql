-- The database of the subscription business. The runner runs this at every start, so it changes nothing that is already there.
do $$ declare r text; begin
  foreach r in array array['checkout_app','payments_app','access_app','gateway_app'] loop
    if not exists (select 1 from pg_roles where rolname = r) then execute format('create role %I login password ''local''', r); end if;
  end loop; end $$;
create schema if not exists checkout authorization checkout_app;
create schema if not exists payments authorization payments_app;
create schema if not exists access authorization access_app;
create schema if not exists gateway authorization gateway_app;
create table if not exists checkout.subscriptions (id text primary key, plan text not null, amount int not null, note text,
  state text not null, created_at timestamptz not null default now(), updated_at timestamptz not null default now());
create sequence if not exists checkout.numbers start 1001;
create table if not exists payments.payments (subscription_id text primary key, amount int not null, card text not null, state text not null,
  held int not null default 0, tries int not null default 1, updated_at timestamptz not null default now());
-- Every payment the gateway told about. Normally one for each subscription.
create table if not exists payments.received (payment_id text primary key, subscription_id text not null, amount int not null, state text not null, at timestamptz not null default now());
create table if not exists access.plans (name text primary key, days int not null);
create table if not exists access.opened (subscription_id text primary key, plan text not null, state text not null, until timestamptz, updated_at timestamptz not null default now());
create table if not exists access.set_aside (topic text, place bigint, body text, at timestamptz default now());
-- The gateway is another company, so Unstuck cannot look in here. It can only ask the gateway.
create table if not exists gateway.payments (id text primary key, ref text not null, amount int not null, state text not null, at timestamptz not null default clock_timestamp());
create index if not exists unfinished on checkout.subscriptions(id) where state not in ('active','cancelled');
create index if not exists moved on checkout.subscriptions(updated_at);
create index if not exists received_for on payments.received(subscription_id);
create index if not exists payments_ref on gateway.payments(ref);
alter table checkout.subscriptions owner to checkout_app; alter sequence checkout.numbers owner to checkout_app;
alter table payments.payments owner to payments_app; alter table payments.received owner to payments_app;
alter table access.plans owner to access_app; alter table access.opened owner to access_app; alter table access.set_aside owner to access_app;
alter table gateway.payments owner to gateway_app;
grant usage on schema checkout to access_app; grant select on checkout.subscriptions to access_app;
grant usage on schema checkout, payments, access to looker;
grant select on all tables in schema checkout, payments, access to looker;
revoke execute on function pg_terminate_backend(int, bigint), pg_cancel_backend(int) from public;
