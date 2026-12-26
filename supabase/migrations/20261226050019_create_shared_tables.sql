create extension if not exists postgis with schema extensions;

-- shared tables for m1/m2 (no profiles or admin_audit here)

create table treeguard.zones (
  id uuid primary key default gen_random_uuid(),
  category text not null check (category in ('leaning_tree', 'broken_branch', 'fallen_tree', 'blocked_road', 'other')),
  anchor extensions.geography(Point, 4326) not null,
  visible_count int not null default 0 check (visible_count >= 0),
  state text not null check (state in ('community_reported', 'corroborated', 'resolved', 'expired', 'removed')),
  activated_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  expires_at timestamptz not null,
  first_corroborated_at timestamptz,
  closed_at timestamptz
);

create table treeguard.reports (
  id uuid primary key default gen_random_uuid(),
  owner_uid text not null references treeguard.profiles(uid),
  zone_id uuid not null references treeguard.zones(id),
  point extensions.geography(Point, 4326) not null,
  captured_at timestamptz not null,
  received_at timestamptz not null default now(),
  category text not null check (category in ('leaning_tree', 'broken_branch', 'fallen_tree', 'blocked_road', 'other')),
  note text,
  object_key text,
  photo_suppressed_at timestamptz,
  visibility text not null default 'visible' check (visibility in ('visible', 'hidden', 'removed'))
);

create table treeguard.report_flags (
  id uuid primary key default gen_random_uuid(),
  report_id uuid not null references treeguard.reports(id),
  flagger_uid text not null references treeguard.profiles(uid),
  reason text not null,
  state text not null default 'open' check (state in ('open', 'reviewed')),
  created_at timestamptz not null default now(),
  reviewed_at timestamptz
);

create table treeguard.alert_events (
  id uuid primary key default gen_random_uuid(),
  zone_id uuid references treeguard.zones(id),
  kind text not null,
  state text not null, -- check constraint pending dean's answer
  expires_at timestamptz not null
);

create table treeguard.alert_deliveries (
  id uuid primary key default gen_random_uuid(),
  event_id uuid not null references treeguard.alert_events(id)
);

create table treeguard.push_attempts (
  delivery_id uuid references treeguard.alert_deliveries(id),
  device_id uuid,
  state text not null, -- check constraint pending dean's answer
  lease_id uuid,
  lease_until timestamptz,
  primary key (delivery_id, device_id)
);

create table treeguard.operation_keys (
  uid text references treeguard.profiles(uid),
  operation text,
  key uuid,
  request_hash text,
  status int,
  outcome jsonb,
  expires_at timestamptz,
  primary key (uid, operation, key)
);