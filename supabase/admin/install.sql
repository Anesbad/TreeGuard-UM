-- Apply after the shared TreeGuard schema and PostGIS. See README.md.
begin;
create schema if not exists api;

create table if not exists treeguard.admin_areas (
    id text primary key check (id ~ '^[a-z][a-z0-9_]{0,31}$'),
    label text not null check (length(label) between 1 and 60),
    bounds extensions.geometry(Polygon, 4326) not null,
    priority smallint not null default 100,
    check (extensions.st_isvalid(bounds) and not extensions.st_isempty(bounds))
);

revoke all on treeguard.admin_areas from public, anon, authenticated;

create or replace function treeguard.admin_require_actor(actor text)
returns void language plpgsql volatile set search_path = '' as $$
begin
    -- Holding this lock through the transaction serialises a write with revocation.
    perform 1 from treeguard.profiles
    where uid = actor and role = 'admin' and state = 'active' for share;
    if not found then
        raise exception using errcode = 'PT403', message = 'ADMIN_REQUIRED';
    end if;
end;
$$;

create or replace function treeguard.admin_area(point extensions.geography)
returns table (id text, label text) language sql stable set search_path = '' as $$
    select a.id, a.label from treeguard.admin_areas a
    where extensions.st_covers(a.bounds, point::extensions.geometry)
    order by a.priority, a.id limit 1
$$;

create or replace function api.m6_queue(actor text, filters jsonb)
returns jsonb language plpgsql security definer set search_path = '' as $$
declare
    starting timestamptz := (filters->>'from')::timestamptz;
    ending timestamptz := (filters->>'to')::timestamptz;
    oldest boolean := coalesce(filters->>'sort', 'newest') = 'oldest';
    cursor_time timestamptz := (filters->>'cursor_at')::timestamptz;
    cursor_id uuid := (filters->>'cursor_id')::uuid;
    results jsonb;
begin
    perform treeguard.admin_require_actor(actor);
    if starting is null or ending is null or ending <= starting or ending - starting > interval '30 days' then
        raise exception using errcode = 'PT422', message = 'INVALID_DATE_RANGE';
    end if;
    with matching as (
        select r.id, r.zone_id, r.category, r.received_at, r.visibility, r.note,
            coalesce(a.id, 'unassigned') as area_id,
            coalesce(a.label, 'Unassigned area') as area,
            case when z.state in ('community_reported','corroborated') and z.expires_at <= now()
                then 'expired' else z.state end as zone_state,
            r.object_key is not null as has_photo,
            r.photo_suppressed_at is not null as photo_hidden,
            coalesce(f.flags, '[]'::jsonb) as flags
        from treeguard.reports r join treeguard.zones z on z.id = r.zone_id
        left join lateral treeguard.admin_area(r.point) a on true
        left join lateral (
            select jsonb_agg(jsonb_build_object('id', flag.id, 'reason', flag.reason)
                order by flag.created_at, flag.id) as flags
            from (
                select id, reason, created_at from treeguard.report_flags
                where report_id = r.id and state = 'open' order by created_at, id limit 25
            ) flag
        ) f on true
        where r.received_at >= starting and r.received_at < ending
          and (filters->>'category' is null or r.category::text = filters->>'category')
          and (filters->>'area' is null or coalesce(a.id, 'unassigned') = filters->>'area')
          and (filters->>'status' is null
              or r.visibility::text = filters->>'status'
              or (filters->>'status' = 'flagged' and f.flags is not null))
          and (cursor_time is null
              or (oldest and (r.received_at, r.id) > (cursor_time, cursor_id))
              or (not oldest and (r.received_at, r.id) < (cursor_time, cursor_id)))
        order by case when oldest then r.received_at end asc,
                 case when oldest then r.id end asc,
                 r.received_at desc, r.id desc
        limit 21
    ), numbered as (
        select *, row_number() over (
            order by case when oldest then received_at end asc,
                     case when oldest then id end asc, received_at desc, id desc
        ) as position from matching
    )
    select jsonb_build_object(
        'reports', coalesce(jsonb_agg(to_jsonb(n) - 'position' order by n.position)
            filter (where n.position <= 20), '[]'::jsonb),
        'next', case when count(*) > 20 then
            (jsonb_agg(jsonb_build_object('at',n.received_at,'id',n.id))
                filter (where n.position = 20))->0 end
    ) into results from numbered n;

    return results || jsonb_build_object('areas', (
        select coalesce(jsonb_agg(jsonb_build_object('id', id, 'label', label) order by label), '[]')
        from treeguard.admin_areas
    ) || jsonb_build_array(jsonb_build_object('id','unassigned','label','Unassigned area')));
end;
$$;

create or replace function api.m6_stats(actor text, starting timestamptz, ending timestamptz)
returns jsonb language plpgsql security definer set search_path = '' as $$
declare result jsonb;
begin
    perform treeguard.admin_require_actor(actor);
    if starting is null or ending is null or ending <= starting or ending - starting > interval '30 days' then
        raise exception using errcode = 'PT422', message = 'INVALID_DATE_RANGE';
    end if;

    with buckets as (
        select r.category::text as category, coalesce(a.label, 'Unassigned area') as area,
               r.visibility::text as status, count(*) as count
        from treeguard.reports r
        left join lateral treeguard.admin_area(r.point) a on true
        where r.received_at >= starting and r.received_at < ending
        group by 1, 2, 3
    ), closures as (
        select count(*) filter (where z.state = 'resolved') as resolved_count,
            count(*) filter (where z.state = 'expired' or
                (z.state in ('community_reported','corroborated') and z.expires_at <= now())) as expired_count,
            round((percentile_cont(0.5) within group (
                order by extract(epoch from (z.closed_at - z.activated_at)) / 60.0
            ) filter (where z.state = 'resolved'))::numeric, 1) as median_minutes
        from treeguard.zones z
        cross join lateral (
            select case when z.state = 'expired' or
                (z.state in ('community_reported','corroborated') and z.expires_at <= now())
                then z.expires_at else z.closed_at end as closure_time
        ) c
        where c.closure_time >= starting and c.closure_time < ending
          and c.closure_time <= now()
    )
    select to_jsonb(c) || jsonb_build_object('from', starting, 'to', ending,
        'total_reports', (select coalesce(sum(count),0) from buckets),
        'buckets', (select coalesce(jsonb_agg(to_jsonb(b) order by b.category,b.area,b.status),'[]') from buckets b)
    ) into result from closures c;
    return result;
end;
$$;

create or replace function api.m6_moderate(actor text, target uuid, action text, reason text,
    request_key uuid, flag uuid default null)
returns jsonb language plpgsql security definer set search_path = '' as $$
declare
    current_time_utc timestamptz := statement_timestamp();
    zone treeguard.zones%rowtype;
    report treeguard.reports%rowtype;
    quantity int;
    corroborated boolean;
    touched integer := 0;
    result jsonb;
    request_digest text;
    saved treeguard.operation_keys%rowtype;
begin
    perform treeguard.admin_require_actor(actor);
    if target is null or request_key is null or action is null or reason is null
        or action not in ('hide_photo','hide_report','remove_report','dismiss_flag','resolve')
        or reason not in ('personal_info','unrelated','unsafe_content','invalid_report','flag_reviewed','hazard_cleared')
        or (action = 'dismiss_flag') <> (flag is not null)
        or (action = 'resolve' and reason <> 'hazard_cleared')
        or (action = 'dismiss_flag' and reason <> 'flag_reviewed')
        or (action not in ('resolve','dismiss_flag') and reason in ('hazard_cleared','flag_reviewed')) then
        raise exception using errcode = 'PT422', message = 'INVALID_MODERATION_ACTION';
    end if;

    -- The report publisher and zone expiry worker share this transaction-scoped lock.
    perform pg_catalog.pg_advisory_xact_lock(12007, 1);
    request_digest := encode(sha256(convert_to(jsonb_build_array(target, action, reason, flag)::text, 'UTF8')), 'hex');
    select * into saved from treeguard.operation_keys
    where uid = actor and operation = 'admin_moderate' and key = request_key;
    if found and saved.expires_at > current_time_utc then
        if saved.request_hash <> request_digest then
            raise exception using errcode = 'PT409', message = 'IDEMPOTENCY_CONFLICT';
        end if;
        return saved.outcome;
    end if;

    if action = 'resolve' then
        select * into zone from treeguard.zones where id = target;
    else
        select * into report from treeguard.reports where id = target;
        if not found then
            raise exception using errcode = 'PT404', message = 'REPORT_NOT_FOUND';
        end if;
        select * into zone from treeguard.zones where id = report.zone_id;
    end if;
    if not found then
        raise exception using errcode = 'PT404', message = 'ZONE_NOT_FOUND';
    end if;

    case action
        when 'resolve' then
            if zone.state <> 'resolved' then
                if zone.state not in ('community_reported','corroborated') or zone.expires_at <= current_time_utc then
                    raise exception using errcode = 'PT409', message = 'ZONE_ALREADY_CLOSED';
                end if;
                zone.state := 'resolved';
                zone.closed_at := current_time_utc;
                touched := 1;
            end if;
        when 'hide_photo' then
            update treeguard.reports set photo_suppressed_at = current_time_utc
            where id = target and visibility <> 'removed' and object_key is not null and photo_suppressed_at is null;
            get diagnostics touched = row_count;
        when 'hide_report' then
            update treeguard.reports set visibility = 'hidden'
            where id = target and visibility = 'visible';
            get diagnostics touched = row_count;
        when 'remove_report' then
            update treeguard.reports set visibility = 'removed'
            where id = target and visibility <> 'removed';
            get diagnostics touched = row_count;
        when 'dismiss_flag' then
            if not exists (select 1 from treeguard.report_flags where id = flag and report_id = target) then
                raise exception using errcode = 'PT404', message = 'FLAG_NOT_FOUND';
            end if;
            update treeguard.report_flags set state = 'reviewed', reviewed_at = current_time_utc
            where id = flag and report_id = target and state = 'open';
            get diagnostics touched = row_count;
    end case;

    if touched = 1 and action <> 'dismiss_flag' then
        if action <> 'resolve' then
            select count(*) into quantity from treeguard.reports
            where zone_id = zone.id and visibility = 'visible';
            zone.visible_count := quantity;
            if zone.state in ('community_reported','corroborated') then
                if zone.expires_at <= current_time_utc then
                    zone.state := 'expired';
                    zone.closed_at := zone.expires_at;
                elsif quantity = 0 then
                    zone.state := 'removed';
                    zone.closed_at := current_time_utc;
                elsif zone.state = 'corroborated' then
                    -- Preserve valid historical corroboration after the original freshness window.
                    -- Pairs must have met the time rules when the later report arrived.
                    select exists (
                        select 1 from treeguard.reports a join treeguard.reports b on b.zone_id = a.zone_id
                        where a.zone_id = zone.id and a.owner_uid <> b.owner_uid
                          and a.visibility = 'visible' and b.visibility = 'visible'
                          and a.object_key is not null and b.object_key is not null
                          and a.photo_suppressed_at is null and b.photo_suppressed_at is null
                          and a.category = zone.category and b.category = zone.category and zone.category <> 'other'
                          and b.received_at between a.received_at and a.received_at + interval '60 minutes'
                          and a.captured_at >= b.received_at - interval '2 hours'
                          and b.captured_at >= b.received_at - interval '2 hours'
                          and b.captured_at between a.captured_at - interval '60 minutes'
                                                and a.captured_at + interval '60 minutes'
                    ) into corroborated;
                    if not corroborated then
                        zone.expires_at := zone.activated_at + interval '24 hours';
                        if zone.expires_at <= current_time_utc then
                            zone.state := 'expired';
                            zone.closed_at := zone.expires_at;
                        else
                            zone.state := 'community_reported';
                        end if;
                    end if;
                end if;
            end if;
        end if;
        update treeguard.zones set state = zone.state, visible_count = zone.visible_count,
            expires_at = zone.expires_at, closed_at = zone.closed_at, updated_at = current_time_utc
        where id = zone.id;

        if zone.state <> 'corroborated' then
            update treeguard.alert_events set state = 'cancelled'
            where zone_id = zone.id and kind = 'targeted' and state in ('pending','expanded');
            update treeguard.push_attempts p set state = 'cancelled', lease_id = null, lease_until = null
            from treeguard.alert_deliveries d join treeguard.alert_events e on e.id = d.event_id
            where p.delivery_id = d.id and e.zone_id = zone.id and e.kind = 'targeted'
              and p.state in ('pending','sending');
        end if;
    end if;

    if touched = 1 then
        insert into treeguard.admin_audit(id, actor_uid, target_id, action, request_id, detail, created_at)
        values (gen_random_uuid(), actor, target::text, action, request_key,
            jsonb_strip_nulls(jsonb_build_object('reason',reason,'flag_id',flag,'zone_id',zone.id)), current_time_utc);
    end if;
    result := jsonb_build_object('changed', touched = 1, 'zone_id', zone.id, 'zone_state', zone.state);
    insert into treeguard.operation_keys(uid, operation, key, request_hash, status, outcome, expires_at)
    values (actor, 'admin_moderate', request_key, request_digest, 200, result, current_time_utc + interval '24 hours')
    on conflict (uid,operation,key) do update set request_hash = excluded.request_hash,
        status = excluded.status, outcome = excluded.outcome, expires_at = excluded.expires_at;
    return result;
end;
$$;

revoke execute on function treeguard.admin_require_actor(text),
    treeguard.admin_area(extensions.geography),
    api.m6_queue(text,jsonb), api.m6_stats(text,timestamptz,timestamptz),
    api.m6_moderate(text,uuid,text,text,uuid,uuid) from public, anon, authenticated;
grant usage on schema api to service_role;
grant execute on function api.m6_queue(text,jsonb), api.m6_stats(text,timestamptz,timestamptz),
    api.m6_moderate(text,uuid,text,text,uuid,uuid) to service_role;
commit;
