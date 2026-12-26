create role unstuck_app login password 'local';
create database unstuck owner unstuck_app;
\connect unstuck unstuck_app
create table looked (id bigserial primary key, key text not null, orders text not null, at timestamptz not null default now(),
  by text not null, steps text not null, answer text not null, seconds numeric not null);
create table fixed (id bigserial primary key, order_id text not null, fix text not null, params text not null, approved_by text not null,
  at timestamptz not null default now(), log text not null, ended text not null);
