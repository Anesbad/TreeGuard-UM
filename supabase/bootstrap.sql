-- SQL editor only. Replace the placeholder with the UID of a verified user who has opened the app.
do $$
declare first_uid text:='REPLACE_VERIFIED_UID';
begin
 perform pg_advisory_xact_lock(12007,1);
 if exists(select from treeguard.profiles where role='admin' and state='active') then
   raise exception 'Use Change roles in the app';
 end if;
 update treeguard.profiles set role='admin' where uid=first_uid and state='active';
 if not found then raise exception 'Verified profile required'; end if;
 insert into treeguard.admin_audit(actor_uid,target_id,action,request_id)
 values('bootstrap',first_uid,'bootstrap_admin',gen_random_uuid());
end $$;
