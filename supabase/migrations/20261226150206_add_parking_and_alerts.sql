create table treeguard.parking_areas (
  id uuid primary key default gen_random_uuid(),
  owner_uid text not null references treeguard.profiles(uid) on delete cascade,
  label text not null check (length(label) between 1 and 40),
  point extensions.geography(Point, 4326) not null,
  created_at timestamptz not null default now()
);

create table treeguard.parked_spots (
  owner_uid text primary key references treeguard.profiles(uid) on delete cascade,
  point extensions.geography(Point, 4326) not null,
  parked_at timestamptz not null default now(),
  expires_at timestamptz not null default (now() + interval '12 hours')
);

create table treeguard.devices (
  id uuid primary key default gen_random_uuid(),
  owner_uid text not null references treeguard.profiles(uid) on delete cascade,
  fcm_token text not null unique,
  enabled boolean not null default true,
  updated_at timestamptz not null default now()
);

alter table treeguard.alert_events
  add column created_at timestamptz not null default now(),
  add column created_by text references treeguard.profiles(uid) on delete set null,
  add column broadcast_text text check (length(broadcast_text) <= 140),
  add column request_id uuid,
  add check (kind in ('targeted', 'broadcast')),
  add check (state in ('pending', 'expanded', 'cancelled', 'expired')),
  add unique (created_by, request_id);

alter table treeguard.alert_deliveries
  add column user_uid text not null references treeguard.profiles(uid) on delete cascade,
  add column created_at timestamptz not null default now(),
  add column read_at timestamptz,
  add unique (event_id, user_uid);

alter table treeguard.push_attempts
  add column attempts smallint not null default 0,
  add column next_attempt_at timestamptz not null default now(),
  add column provider_code text,
  add check (state in ('pending', 'sending', 'sent', 'dead', 'cancelled')),
  add foreign key (device_id) references treeguard.devices(id) on delete cascade;

alter table treeguard.report_flags
  add unique (report_id, flagger_uid),
  add check (reason in ('personal_info', 'unrelated', 'unsafe_content'));

create unique index on treeguard.alert_events (zone_id) where kind = 'targeted';