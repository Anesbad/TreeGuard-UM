-- Keep the existing inbox, alert settings and moderation history. No delivery to devices.
create or replace function treeguard.expand_event() returns trigger language plpgsql set search_path=treeguard,pg_catalog as $$
begin
 insert into alert_deliveries(event_id,user_uid) select event_id,uid from eligible where event_id=new.id
   on conflict do nothing;
 update alert_events set state='expanded' where id=new.id;
 return null;
end $$;

create or replace function api.campus_change(actor text,op text,target uuid,body jsonb,request_key uuid)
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

create or replace function treeguard.refresh_zone(zid uuid) returns void language plpgsql set search_path=treeguard,pg_catalog as $$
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
 end if;
end $$;

create or replace function api.remove_profile(actor text) returns jsonb language plpgsql security definer set search_path=treeguard,pg_catalog as $$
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
 delete from report_flags where flagger_uid=actor;
 delete from operation_keys where uid=actor;
 insert into deletions(uid) values(actor) on conflict do nothing;
 return '{"ok":true}';
end $$;

create or replace function api.sweep_media(deleted text[]) returns jsonb language plpgsql security definer set search_path=treeguard,pg_catalog as $$
declare result jsonb;
begin
 perform pg_advisory_xact_lock(12007,1);
 update zones set state='expired',closed_at=expires_at,updated_at=now()
   where state in ('community_reported','corroborated') and expires_at<=now();
 update alert_events set state='expired' where expires_at<=now() and state in ('pending','expanded');
 delete from parked_spots where expires_at<=now();
 delete from operation_keys where expires_at<=now();
 delete from rate_windows where starts<now()-interval '24 hours';
 delete from admin_audit where created_at<now()-interval '30 days';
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

drop function api.claim_push(), api.push_target(uuid), api.finish_push(uuid,text,text,integer);
drop table treeguard.push_attempts, treeguard.devices;

create index on treeguard.report_flags(flagger_uid);

-- Only the same deliveries that can appear in this account's inbox count as unread.
create or replace function api.m1_me(actor text)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  result jsonb;
begin
  -- Insert new user with defaults (reporter + active handled by table defaults)
  insert into treeguard.profiles (uid)
  values (actor)
  on conflict (uid) do nothing;

  select jsonb_build_object(
    'uid', p.uid,
    'role', p.role,
    'state', p.state,
    'targeted_enabled', p.targeted_enabled,
    'broadcast_enabled', p.broadcast_enabled,
    'unread_alerts', (select count(*) from treeguard.alert_deliveries d
      join treeguard.alert_events e on e.id=d.event_id
      left join treeguard.zone_summary z on z.id=e.zone_id
      where d.user_uid=p.uid and d.read_at is null and d.created_at>now()-interval '14 days'
        and (e.kind='broadcast' or z.id is not null))
  )
  into result
  from treeguard.profiles p
  where p.uid = actor;

  return result;
end;
$$;


-- Supabase installs this event trigger on hosted databases only.
do $$
begin
 if to_regprocedure('public.rls_auto_enable()') is not null then
   revoke execute on function public.rls_auto_enable() from public,anon,authenticated;
 end if;
end $$;
