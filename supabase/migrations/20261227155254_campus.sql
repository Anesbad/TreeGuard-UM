-- M4/M5. The verified gateway supplies actor and validates pins against m2-boundary.json.
insert into treeguard.admin_areas(id,label,bounds,priority) values
 ('um_north','UM north',extensions.st_makeenvelope(101.64,3.126,101.68,3.15,4326),200),
 ('um_central','UM central',extensions.st_makeenvelope(101.64,3.120,101.68,3.126,4326),201),
 ('um_south','UM south',extensions.st_makeenvelope(101.64,3.10,101.68,3.120,4326),202)
on conflict do nothing;

create index on treeguard.reports(zone_id,received_at desc);
create index on treeguard.reports(owner_uid,received_at desc);
create index on treeguard.zones using gist(anchor);
create table treeguard.rate_windows (
 uid text, route text, starts timestamptz, hits int not null, primary key(uid,route,starts)
);
create function api.consume_quota(actor text, route_name text) returns void
language plpgsql security definer set search_path=treeguard,pg_catalog as $$
declare n int;
begin
 insert into rate_windows values(actor,route_name,date_trunc('minute',now()),1)
 on conflict(uid,route,starts) do update set hits=rate_windows.hits+1 returning hits into n;
 if n > (case route_name when 'zones' then 60 when 'photo' then 30 else 12 end) then
   raise exception using errcode='PT429',message='RATE_LIMIT';
 end if;
end $$;

create view treeguard.zone_summary as
 select id,category,visible_count,updated_at,expires_at,35 radius_m,
   round(extensions.st_y(anchor::extensions.geometry)::numeric,4) lat,
   round(extensions.st_x(anchor::extensions.geometry)::numeric,4) lng,
   case when expires_at<=now() and state in ('community_reported','corroborated')
     then 'expired' else state end state
 from treeguard.zones where state<>'removed';

create function api.campus_zones(actor text,target uuid,after_id uuid,amount int,bbox numeric[])
returns jsonb language plpgsql security definer set search_path=treeguard,pg_catalog as $$
declare result jsonb;
begin
 if not exists(select from profiles where uid=actor and state='active') then
   raise exception using errcode='PT403',message='PROFILE_REQUIRED';
 end if;
 if target is null then
   with page as (select * from zone_summary where state in ('community_reported','corroborated')
     and (after_id is null or id>after_id)
     and (bbox is null or (lng between bbox[1] and bbox[3] and lat between bbox[2] and bbox[4]))
     order by id limit least(amount,100))
   select jsonb_build_object('zones',coalesce(jsonb_agg(page order by id),'[]'),
     'next_cursor',case when count(*)=amount then (array_agg(id order by id desc))[1] end)
   into result from page;
 else
   select to_jsonb(z) into result from zone_summary z where id=target;
   if not found then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
   with page as (select id report_id,captured_at,received_at,
      object_key is not null and photo_suppressed_at is null photo_available
     from reports where zone_id=target and visibility='visible'
     and result->>'state' in ('community_reported','corroborated')
     and (after_id is null or (received_at,id)<(select received_at,id from reports where id=after_id and zone_id=target))
     order by received_at desc,id desc limit least(amount,10))
   select result || jsonb_build_object('reports',coalesce(jsonb_agg(page order by received_at desc,report_id desc),'[]'),
     'next_cursor',case when count(*)=least(amount,10) then (array_agg(report_id order by received_at,report_id))[1] end)
   into result from page;
 end if;
 return result;
end $$;

create function api.flag_photo(actor text,target uuid,reason_code text) returns jsonb
language plpgsql security definer set search_path=treeguard,pg_catalog as $$
declare fid uuid;
begin
 perform pg_advisory_xact_lock(12007,1);
 if not exists(select from profiles where uid=actor and state='active') or
    not exists(select from reports r join zone_summary z on z.id=r.zone_id where r.id=target
      and r.visibility='visible' and r.object_key is not null and r.photo_suppressed_at is null
      and z.state in ('corroborated','community_reported')) then
   raise exception using errcode='PT404',message='NOT_FOUND';
 end if;
 if reason_code not in ('personal_info','unrelated','unsafe_content') or reason_code is null then
   raise exception using errcode='PT422',message='INVALID_INPUT';
 end if;
 select id into fid from report_flags where flagger_uid=actor and report_id=target;
 if not found then
   if (select count(*) from report_flags where flagger_uid=actor and created_at>now()-interval '1 hour')>=10 then
      raise exception using errcode='PT429',message='RATE_LIMIT';
   end if;
   insert into report_flags(report_id,flagger_uid,reason) values(target,actor,reason_code) returning id into fid;
 end if;
 return jsonb_build_object('flag_id',fid);
end $$;

-- Share the team's two parking tables for both the owner projection and proximity checks.
create view treeguard.parking as
 select id,owner_uid,label,point,null::timestamptz expires_at from treeguard.parking_areas
 union all
 select null::uuid,owner_uid,null::text,point,expires_at from treeguard.parked_spots;
create index on treeguard.parking_areas using gist(point);
create index on treeguard.parked_spots using gist(point);
create index on treeguard.parking_areas(owner_uid);
create index on treeguard.alert_deliveries(user_uid,created_at desc);
create index on treeguard.push_attempts(state,next_attempt_at);
alter table treeguard.admin_audit alter column request_id set default gen_random_uuid();

create view treeguard.eligible as
 select e.id event_id,p.uid,e.kind,e.zone_id from treeguard.alert_events e
 join treeguard.profiles p on p.state='active'
 left join treeguard.zones z on z.id=e.zone_id
 where e.expires_at>now() and e.state in ('pending','expanded') and
 ((e.kind='broadcast' and p.broadcast_enabled) or
  (e.kind='targeted' and p.targeted_enabled and z.state='corroborated' and z.expires_at>now()
   and exists(select from treeguard.parking a where a.owner_uid=p.uid
      and (a.expires_at is null or a.expires_at>now()) and extensions.st_dwithin(z.anchor,a.point,65))));

-- Expand immediately in the publisher transaction so inbox access never depends on FCM or cron.
create function treeguard.expand_event() returns trigger language plpgsql set search_path=treeguard,pg_catalog as $$
begin
 insert into alert_deliveries(event_id,user_uid) select event_id,uid from eligible where event_id=new.id
   on conflict do nothing;
 insert into push_attempts(delivery_id,device_id,state)
   select d.id,v.id,'pending' from alert_deliveries d join devices v on v.enabled and v.owner_uid=d.user_uid
   join eligible x on x.event_id=d.event_id and x.uid=d.user_uid where d.event_id=new.id
   on conflict(delivery_id,device_id) do update set state='pending' where push_attempts.state='cancelled';
 update alert_events set state='expanded' where id=new.id;
 return null;
end $$;
create trigger expand_event after insert or update of state on treeguard.alert_events
 for each row when (new.state='pending') execute function treeguard.expand_event();

create function treeguard.resume_event() returns trigger language plpgsql set search_path=treeguard,pg_catalog as $$
begin
 update alert_events set state='pending' where zone_id=new.id and kind='targeted'
   and state='cancelled' and expires_at>now();
 return null;
end $$;
create trigger resume_event after update of state on treeguard.zones for each row
 when (old.state='community_reported' and new.state='corroborated') execute function treeguard.resume_event();

create function api.alert_inbox(actor text,after_id uuid,amount int) returns jsonb
language sql security definer set search_path=treeguard,pg_catalog as $$
 with page as (
   select d.id,d.created_at,d.read_at,e.kind,e.zone_id,z.state zone_state,
     coalesce(e.broadcast_text,initcap(replace(z.category,'_',' ')) || ' near your parking location') message
   from alert_deliveries d join alert_events e on e.id=d.event_id
   join profiles p on p.uid=d.user_uid and p.state='active'
   left join zone_summary z on z.id=e.zone_id
   where d.user_uid=actor and d.created_at>now()-interval '14 days'
    and (e.kind='broadcast' or z.id is not null)
    and (after_id is null or (d.created_at,d.id)<(select created_at,id from alert_deliveries where user_uid=actor and id=after_id))
   order by d.created_at desc,d.id desc limit least(amount,50))
 select jsonb_build_object('alerts',coalesce(jsonb_agg(page order by created_at desc,id desc),'[]'),
   'next_cursor',case when count(*)=amount then (array_agg(id order by created_at,id))[1] end) from page
$$;

create function api.parking_state(actor text) returns jsonb language sql security definer set search_path=treeguard,pg_catalog as $$
 select jsonb_build_object('targeted_enabled',p.targeted_enabled,'broadcast_enabled',p.broadcast_enabled,
 'locations',coalesce((select jsonb_agg(jsonb_build_object('id',a.id,'label',label,'expires_at',expires_at,
   'lat',extensions.st_y(point::extensions.geometry),'lng',extensions.st_x(point::extensions.geometry)) order by label)
   from parking a where a.owner_uid=p.uid and (expires_at is null or expires_at>now())),'[]'))
 from profiles p where p.uid=actor and p.state='active'
$$;

create function api.campus_change(actor text,op text,target uuid,body jsonb,request_key uuid)
returns jsonb language plpgsql security definer set search_path=treeguard,pg_catalog as $$
declare pos extensions.geography; result jsonb:='{"ok":true}'; saved operation_keys%rowtype;
 digest text:=encode(sha256(convert_to(body::text,'UTF8')),'hex'); eid uuid;
begin
 if op='broadcast' then
   perform pg_advisory_xact_lock(12007,1);
   perform treeguard.admin_require_actor(actor);
 end if;
 perform from profiles where uid=actor and state='active' for update;
 if not found then raise exception using errcode='PT403',message='PROFILE_REQUIRED'; end if;
 if op in ('spot','broadcast') then
   if request_key is null then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
   select * into saved from operation_keys where uid=actor and operation=op and key=request_key;
   if found and saved.expires_at>now() then
     if saved.request_hash<>digest then raise exception using errcode='PT409',message='IDEMPOTENCY_CONFLICT'; end if;
     return saved.outcome;
   end if;
 end if;
 if op in ('area','spot') then
   pos:=extensions.st_setsrid(extensions.st_makepoint((body->>'lng')::float8,(body->>'lat')::float8),4326);
 end if;
 case op
 when 'area' then
   if not exists(select from parking_areas where owner_uid=actor and id=target)
      and (select count(*) from parking_areas where owner_uid=actor)>=3 then
     raise exception using errcode='PT409',message='AREA_LIMIT';
   end if;
   insert into parking_areas(id,owner_uid,label,point) values(target,actor,trim(body->>'label'),pos)
     on conflict(id) do update set label=excluded.label,point=excluded.point
     where parking_areas.owner_uid=actor;
   if not found then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
 when 'delete_area' then delete from parking_areas where id=target and owner_uid=actor;
 when 'spot' then
   delete from parked_spots where owner_uid=actor;
   insert into parked_spots(owner_uid,point,expires_at) values(actor,pos,now()+interval '12 hours')
    returning jsonb_build_object('expires_at',expires_at) into result;
 when 'delete_spot' then delete from parked_spots where owner_uid=actor;
 when 'preferences' then
   update profiles set targeted_enabled=(body->>'targeted_enabled')::boolean,
      broadcast_enabled=(body->>'broadcast_enabled')::boolean where uid=actor;
 when 'device' then
   delete from devices where fcm_token=body->>'token' and id<>target;
   insert into devices(id,owner_uid,fcm_token) values(target,actor,body->>'token')
    on conflict(id) do update set fcm_token=excluded.fcm_token,enabled=true,updated_at=now() where devices.owner_uid=actor;
   if not found then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
 when 'delete_device' then delete from devices where id=target and owner_uid=actor;
 when 'read' then
   update alert_deliveries set read_at=coalesce(read_at,now()) where id=target and user_uid=actor;
   if not found then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
 when 'broadcast' then
   if exists(select from alert_events where kind='broadcast' and created_at>now()-interval '30 minutes') then
     raise exception using errcode='PT429',message='BROADCAST_LIMIT';
   end if;
   insert into alert_events(kind,state,created_by,broadcast_text,request_id,expires_at)
     values('broadcast','pending',actor,trim(body->>'message'),request_key,now()+interval '30 minutes') returning id into eid;
   insert into admin_audit(actor_uid,target_id,action,request_id) values(actor,eid::text,op,request_key);
   result:=jsonb_build_object('event_id',eid);
 else raise exception using errcode='PT422',message='INVALID_INPUT';
 end case;
 if op in ('spot','broadcast') then
   insert into operation_keys values(actor,op,request_key,digest,case when op='spot' then 200 else 202 end,result,now()+interval '24 hours')
    on conflict(uid,operation,key) do update set request_hash=digest,outcome=result,expires_at=excluded.expires_at;
 end if;
 return result;
end $$;

create function api.claim_push() returns jsonb language plpgsql security definer set search_path=treeguard,pg_catalog as $$
declare result jsonb;
begin
 update push_attempts p set state='cancelled',lease_id=null,lease_until=null
 where state in ('pending','sending') and not exists(
   select from alert_deliveries d join eligible e on e.event_id=d.event_id and e.uid=d.user_uid
   join devices v on v.enabled and v.owner_uid=d.user_uid where d.id=p.delivery_id and v.id=p.device_id);
 with due as (
   select delivery_id,device_id from push_attempts where (state='pending' and next_attempt_at<=now())
    or (state='sending' and lease_until<=now()) order by next_attempt_at limit 25 for update skip locked
 ), claimed as (
   update push_attempts p set state='sending',lease_id=gen_random_uuid(),lease_until=now()+interval '90 seconds',attempts=attempts+1
   from due where p.delivery_id=due.delivery_id and p.device_id=due.device_id returning p.lease_id)
 select coalesce(jsonb_agg(lease_id),'[]') into result from claimed;
 return result;
end $$;

create function api.push_target(lease uuid) returns jsonb language sql security definer set search_path=treeguard,pg_catalog as $$
 select jsonb_build_object('alert_id',p.delivery_id,'token',v.fcm_token,'uid',v.owner_uid)
 from push_attempts p join alert_deliveries d on d.id=p.delivery_id
 join eligible e on e.event_id=d.event_id and e.uid=d.user_uid
 join devices v on v.enabled and v.id=p.device_id and v.owner_uid=d.user_uid
 where lease_id=lease and p.state='sending' and p.lease_until>now()
$$;
create function api.finish_push(lease uuid,outcome text,registration text,delay_seconds int) returns void
language plpgsql security definer set search_path=treeguard,pg_catalog as $$
declare dev uuid;
begin
 update push_attempts set state=case when outcome='invalid' or (outcome='pending' and attempts>=6) then 'dead' else outcome end,
   lease_id=null,lease_until=null,next_attempt_at=now()+make_interval(secs=>greatest(delay_seconds,least(600,30*power(2,attempts))))
 where lease_id=lease and state='sending' and lease_until>now() returning device_id into dev;
 if outcome='invalid' then delete from devices where id=dev and fcm_token=registration; end if;
end $$;

-- Recompute after account deletion or deactivation, without exposing other accounts' reports.
create function treeguard.refresh_zone(zid uuid) returns void language plpgsql set search_path=treeguard,pg_catalog as $$
declare n int; z zones%rowtype;
begin
 select * into z from zones where id=zid;
 select count(*) into n from reports where zone_id=zid and visibility='visible';
 if z.state in ('corroborated','community_reported') then
   if n=0 then z.state:='removed'; z.closed_at:=now();
   elsif z.state='corroborated' and not exists(
     select from reports a join reports b on a.zone_id=b.zone_id and a.owner_uid<>b.owner_uid
      join profiles pa on pa.uid=a.owner_uid and pa.state='active'
      join profiles pb on pb.uid=b.owner_uid and pb.state='active'
      where a.zone_id=zid and a.visibility='visible' and b.visibility='visible'
       and a.object_key is not null and b.object_key is not null
       and a.photo_suppressed_at is null and b.photo_suppressed_at is null
       and a.category=z.category and b.category=z.category and z.category<>'other'
       and b.received_at between a.received_at and a.received_at+interval '1 hour'
       and least(a.captured_at,b.captured_at)>=b.received_at-interval '2 hours'
       and abs(extract(epoch from a.captured_at-b.captured_at))<=3600) then
     z.state:='community_reported'; z.expires_at:=z.activated_at+interval '24 hours';
   end if;
   if z.state<>'removed' and z.expires_at<=now() then z.state:='expired';z.closed_at:=z.expires_at;end if;
 end if;
 update zones set state=z.state,expires_at=z.expires_at,closed_at=z.closed_at,visible_count=n,updated_at=now() where id=zid;
 if z.state<>'corroborated' then
   update alert_events set state='cancelled' where zone_id=zid and state in ('pending','expanded');
   update push_attempts p set state='cancelled',lease_id=null,lease_until=null
    from alert_deliveries d join alert_events e on d.event_id=e.id
    where d.id=p.delivery_id and e.zone_id=zid and p.state in ('pending','sending');
 end if;
end $$;

create function treeguard.disabled_profile() returns trigger language plpgsql set search_path=treeguard,pg_catalog as $$
declare zid uuid;
begin
 perform pg_advisory_xact_lock(12007,1);
 for zid in select distinct zone_id from reports where owner_uid=new.uid loop
   perform refresh_zone(zid);
 end loop;
 return null;
end $$;
create trigger disabled_profile after update of state on treeguard.profiles for each row
 when (new.state='disabled' and old.state='active') execute function treeguard.disabled_profile();

create table treeguard.deletions(uid text primary key,requested_at timestamptz default now());
create function api.remove_profile(actor text) returns jsonb language plpgsql security definer set search_path=treeguard,pg_catalog as $$
begin
 perform pg_advisory_xact_lock(12007,1);
 if exists(select from profiles where uid=actor and role='admin') and
    not exists(select from profiles where uid<>actor and role='admin' and state='active') then
   raise exception using errcode='PT409',message='LAST_ADMIN';
 end if;
 update reports set visibility='removed' where owner_uid=actor;
 update profiles set state='disabled',targeted_enabled=false,broadcast_enabled=false where uid=actor;
 delete from parking_areas where owner_uid=actor;
 delete from parked_spots where owner_uid=actor;
 delete from devices where owner_uid=actor;
 delete from report_flags where flagger_uid=actor;
 delete from operation_keys where uid=actor;
 insert into deletions(uid) values(actor) on conflict do nothing;
 return '{"ok":true}';
end $$;

-- Private storage objects must be removed through the Storage API. Keep their keys until acknowledged.
create function api.sweep_media(deleted text[]) returns jsonb language plpgsql security definer set search_path=treeguard,pg_catalog as $$
declare result jsonb;
begin
 perform pg_advisory_xact_lock(12007,1);
 update zones set state='expired',closed_at=expires_at,updated_at=now()
   where state in ('community_reported','corroborated') and expires_at<=now();
 update alert_events set state='expired' where expires_at<=now() and state in ('pending','expanded');
 delete from parked_spots where expires_at<=now();
 delete from devices where updated_at<now()-interval '30 days';
 delete from operation_keys where expires_at<=now();
 delete from rate_windows where starts<now()-interval '24 hours';
 delete from admin_audit where created_at<now()-interval '30 days';
 delete from push_attempts where delivery_id in (
   select id from alert_deliveries where created_at<now()-interval '14 days' or user_uid in (select uid from deletions));
 delete from alert_deliveries where created_at<now()-interval '14 days' or user_uid in (select uid from deletions);
 delete from alert_events e where created_at<now()-interval '14 days' and not exists(select from alert_deliveries where event_id=e.id);
 update reports set object_key=null where object_key=any(deleted);
 with doomed as (select r.id from reports r join zones z on z.id=r.zone_id where r.object_key is null and
   (z.closed_at<now()-interval '30 days' or owner_uid in (select uid from deletions)))
 delete from report_flags where report_id in (select id from doomed);
 delete from reports r using zones z where r.zone_id=z.id and r.object_key is null and
   (z.closed_at<now()-interval '30 days' or owner_uid in (select uid from deletions));
 delete from zones z where closed_at<now()-interval '30 days' and not exists(select from reports where zone_id=z.id)
    and not exists(select from alert_events where zone_id=z.id);
 -- Retain disabled profile through the lifetime of any previously issued ID token.
 delete from profiles p using deletions d where p.uid=d.uid and d.requested_at<now()-interval '2 hours'
   and not exists(select from reports where owner_uid=p.uid);
 delete from deletions d where not exists(select from profiles where uid=d.uid);
 with keys as (
   select r.object_key k from reports r join zones z on z.id=r.zone_id where r.object_key is not null
     and (r.visibility='removed' or z.closed_at<now()-interval '7 days')
   union all
   select o.name from storage.objects o where bucket_id='report-photos' and created_at<now()-interval '24 hours'
     and not exists(select from reports where object_key=o.name) limit 50)
 select coalesce(jsonb_agg(k),'[]') into result from keys;
 return result;
end $$;

revoke all on all tables in schema treeguard from public,anon,authenticated;
revoke execute on all functions in schema treeguard from public,anon,authenticated;
revoke execute on all functions in schema api from public,anon,authenticated;
grant execute on all functions in schema api to service_role;

-- Use the same active-reporter and freshness rules for moderation and account removal.
create or replace function api.m6_moderate(actor text, target uuid, action text, reason text,
    request_key uuid, flag uuid default null)
returns jsonb language plpgsql security definer set search_path = '' as $$
declare
    current_time_utc timestamptz := statement_timestamp();
    zone treeguard.zones%rowtype;
    report treeguard.reports%rowtype;
    touched integer := 0;
    result jsonb;
    request_digest text;
    saved treeguard.operation_keys%rowtype;
begin
    perform pg_catalog.pg_advisory_xact_lock(12007,1);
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
        if action='resolve' then
            update treeguard.zones set state='resolved',closed_at=current_time_utc where id=zone.id;
        end if;
        perform treeguard.refresh_zone(zone.id);
        select * into zone from treeguard.zones where id=zone.id;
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
