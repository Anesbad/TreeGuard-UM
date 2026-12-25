-- Requires the team's base tables, profiles and PostGIS (extensions).
begin;
create schema if not exists api;
alter table treeguard.reports
    add column if not exists request_hash text,
    add column if not exists source text,
    add column if not exists accuracy_m real,
    add column if not exists ai_category text,
    add column if not exists ai_score real,
    add column if not exists model_version text,
    add column if not exists fallback_reason text,
    add column if not exists photo_share_consent_version text;

create or replace function api.m2_publish(actor text, body jsonb, digest text, photo_key text)
returns jsonb language plpgsql security definer set search_path='' as $$
declare
    rid uuid := (body->>'report_id')::uuid;
    pos extensions.geography := extensions.st_setsrid(extensions.st_makepoint(
        (body->>'lng')::float8,(body->>'lat')::float8),4326)::extensions.geography;
    cat text := body->>'category';
    observed timestamptz := (body->>'captured_at')::timestamptz;
    current_at timestamptz := now();
    zone treeguard.zones%rowtype;
    rec treeguard.reports%rowtype;
    replay boolean;
begin
    perform 1 from treeguard.profiles where uid=actor and state='active' for share;
    if not found then raise exception using errcode='PT403',message='PROFILE_REQUIRED'; end if;
    perform pg_catalog.pg_advisory_xact_lock(12007,1);
    select * into rec from treeguard.reports where id=rid;
    replay:=found;
    if replay then
        if rec.owner_uid is distinct from actor or rec.request_hash is distinct from digest then
            raise exception using errcode='PT409',message='IDEMPOTENCY_CONFLICT';
        end if;
        select * into zone from treeguard.zones where id=rec.zone_id;
    else
        if observed < current_at-interval '24 hours' or observed>current_at+interval '5 minutes' then
            raise exception using errcode='PT422',message='CAPTURE_TOO_OLD';
        end if;
        if (select count(*) from treeguard.reports where owner_uid=actor and received_at>current_at-interval '1 hour')>=3
          or (select count(*) from treeguard.reports where owner_uid=actor and received_at>current_at-interval '1 day')>=10 then
            raise exception using errcode='PT429',message='REPORT_LIMIT';
        end if;
        select * into zone from treeguard.zones z where z.category=cat
          and z.state in ('community_reported','corroborated') and z.expires_at>current_at
          and extensions.st_dwithin(z.anchor,pos,25)
          order by extensions.st_distance(z.anchor,pos),z.id limit 1;
        if not found then
            insert into treeguard.zones(id,category,anchor,visible_count,state,activated_at,updated_at,expires_at)
            values(gen_random_uuid(),cat,pos,1,'community_reported',current_at,current_at,current_at+interval '24 hours')
            returning * into zone;
        else
            update treeguard.zones set visible_count=visible_count+1,updated_at=current_at where id=zone.id;
        end if;
        insert into treeguard.reports(id,owner_uid,zone_id,point,captured_at,received_at,category,note,object_key,
            visibility,request_hash,source,accuracy_m,ai_category,ai_score,model_version,fallback_reason,photo_share_consent_version)
        values(rid,actor,zone.id,pos,observed,current_at,cat,body->>'note',photo_key,'visible',digest,
            body->>'location_source',(body->>'accuracy_m')::real,body->>'ai_category',(body->>'ai_score')::real,
            body->>'model_version',body->>'fallback_reason',body->>'photo_share_consent_version') returning * into rec;
        if zone.state='community_reported' and cat<>'other' and observed>=current_at-interval '2 hours'
          and exists(select 1 from treeguard.reports r join treeguard.profiles p on p.uid=r.owner_uid
            where r.zone_id=zone.id and r.owner_uid<>actor and p.state='active' and r.category=cat
              and r.visibility='visible' and r.photo_suppressed_at is null and r.object_key is not null
              and r.captured_at>=current_at-interval '2 hours' and r.received_at>=current_at-interval '1 hour'
              and abs(extract(epoch from r.captured_at-observed))<=3600) then
            update treeguard.zones set state='corroborated',first_corroborated_at=coalesce(first_corroborated_at,current_at),
                expires_at=coalesce(first_corroborated_at,current_at)+interval '72 hours' where id=zone.id returning * into zone;
            if not exists(select 1 from treeguard.alert_events where zone_id=zone.id and kind='targeted') then
                insert into treeguard.alert_events(id,zone_id,kind,state,expires_at)
                values(gen_random_uuid(),zone.id,'targeted','pending',current_at+interval '30 minutes');
            end if;
        end if;
    end if;
    return jsonb_build_object('replay',replay,'report_id',rid,'zone_id',zone.id,'zone_state',zone.state,
        'received_at',rec.received_at,'visibility',rec.visibility,'category',cat,'captured_at',observed);
end;
$$;

create or replace function api.m2_mine(actor text, after_id uuid, amount int)
returns jsonb language sql security definer set search_path='' as $$
    with page as (
        select r.id report_id,r.zone_id,r.visibility,r.category,r.captured_at,r.received_at,
            r.photo_suppressed_at is not null photo_hidden,
            case when z.state in ('community_reported','corroborated') and z.expires_at<=now()
                 then 'expired' else z.state end zone_state
        from treeguard.reports r join treeguard.zones z on z.id=r.zone_id
        join treeguard.profiles p on p.uid=r.owner_uid and p.state='active'
        where r.owner_uid=actor and (after_id is null or
            (r.received_at,r.id)<(select received_at,id from treeguard.reports where id=after_id and owner_uid=actor))
        order by r.received_at desc,r.id desc limit least(50,amount))
    select jsonb_build_object('reports',coalesce(jsonb_agg(to_jsonb(page) order by received_at desc, report_id desc),'[]'::jsonb),
        'next_cursor',case when count(*)=amount then (array_agg(report_id order by received_at, report_id))[1] end)
    from page;
$$;

create or replace function api.m2_photo(actor text, target uuid)
returns text language sql security definer set search_path='' as $$
    select r.object_key from treeguard.reports r join treeguard.zones z on z.id=r.zone_id
    join treeguard.profiles p on p.uid=actor and p.state='active'
    where r.id=target and r.visibility<>'removed' and (p.role='admin' or
        (r.photo_suppressed_at is null and r.visibility='visible' and (r.owner_uid=actor or
            (z.state in ('community_reported','corroborated') and z.expires_at>now()))));
$$;
revoke all on function api.m2_publish(text,jsonb,text,text),api.m2_mine(text,uuid,int),api.m2_photo(text,uuid)
    from public,anon,authenticated;
grant usage on schema api to service_role;
grant execute on function api.m2_publish(text,jsonb,text,text),api.m2_mine(text,uuid,int),api.m2_photo(text,uuid)
    to service_role;
commit;
