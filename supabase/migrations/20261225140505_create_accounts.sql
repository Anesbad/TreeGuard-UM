create schema if not exists treeguard;

create table treeguard.profiles (
    uid text primary key,
    role text not null default 'reporter' check (role in ('reporter', 'admin')),
    state text not null default 'active' check (state in ('active', 'disabled')),
    targeted_enabled boolean not null default false,
    broadcast_enabled boolean not null default false,
    created_at timestamptz not null default now()
);

create table treeguard.admin_audit (
    id uuid primary key default gen_random_uuid(),
    actor_uid text not null,
    target_id text not null,
    action text not null,
    request_id uuid,
    detail jsonb,
    created_at timestamptz not null default now()
);