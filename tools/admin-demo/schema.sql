-- Disposable fixture schema. Use only with the local demo server and integration tests.
create schema extensions;
create extension postgis with schema extensions;
create schema treeguard;
create role anon;
create role authenticated;
create role service_role;

create table treeguard.profiles (uid text primary key, role text not null, state text not null);
create table treeguard.zones (
    id uuid primary key, category text not null, anchor extensions.geography(Point,4326),
    visible_count int not null, state text not null, activated_at timestamptz not null,
    updated_at timestamptz not null, expires_at timestamptz not null,
    first_corroborated_at timestamptz, closed_at timestamptz
);
create table treeguard.reports (
    id uuid primary key, owner_uid text references treeguard.profiles(uid),
    zone_id uuid references treeguard.zones(id), point extensions.geography(Point,4326),
    captured_at timestamptz not null, received_at timestamptz not null, category text not null, note text,
    object_key text, photo_suppressed_at timestamptz, visibility text not null
);
create table treeguard.report_flags (
    id uuid primary key, report_id uuid references treeguard.reports(id), flagger_uid text,
    reason text not null, state text not null, created_at timestamptz not null, reviewed_at timestamptz
);
create table treeguard.alert_events (
    id uuid primary key, zone_id uuid references treeguard.zones(id), kind text not null,
    state text not null, expires_at timestamptz not null
);
create table treeguard.alert_deliveries (id uuid primary key, event_id uuid references treeguard.alert_events(id));
create table treeguard.push_attempts (
    delivery_id uuid references treeguard.alert_deliveries(id), device_id uuid,
    state text not null, lease_id uuid, lease_until timestamptz, primary key (delivery_id, device_id)
);
create table treeguard.admin_audit (
    id uuid primary key, actor_uid text, target_id text, action text, request_id uuid,
    detail jsonb, created_at timestamptz
);
create table treeguard.operation_keys (
    uid text references treeguard.profiles(uid), operation text, key uuid, request_hash text,
    status int, outcome jsonb, expires_at timestamptz, primary key(uid, operation, key)
);
