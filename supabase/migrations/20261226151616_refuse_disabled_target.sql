create or replace function api.m1_set_role(actor text, target text, new_role text)
returns jsonb language plpgsql security definer set search_path = '' as $$
declare
    old_role text;
    target_state text;
begin
    perform pg_advisory_xact_lock(12007, 1);

    -- Check 1: is the person asking an active Admin?
    if not exists (
        select 1 from treeguard.profiles p
        where p.uid = actor and p.role = 'admin' and p.state = 'active'
    ) then
        raise exception using errcode = 'PT403', message = 'ADMIN_REQUIRED';
    end if;

    -- Check 2: does the other user exist and is their account active?
    select p.role, p.state into old_role, target_state from treeguard.profiles p
    where p.uid = target;
    if not found then
        raise exception using errcode = 'PT404', message = 'USER_NOT_FOUND';
    end if;
    if target_state <> 'active' then
        raise exception using errcode = 'PT409', message = 'TARGET_DISABLED';
    end if;

    -- Check 3: is this the last Admin?
    if old_role = 'admin' and new_role = 'reporter' and not exists (
        select 1 from treeguard.profiles p
        where p.uid <> target and p.role = 'admin' and p.state = 'active'
    ) then
        raise exception using errcode = 'PT409', message = 'LAST_ADMIN';
    end if;

    -- Change the role and write it down
    update treeguard.profiles set role = new_role where uid = target;
    insert into treeguard.admin_audit (actor_uid, target_id, action, detail)
    values (actor, target, 'role_change',
        jsonb_build_object('old', old_role, 'new', new_role));

    return jsonb_build_object('uid', target, 'role', new_role);
end;
$$;

revoke all on function api.m1_set_role(text, text, text) from public, anon, authenticated;
grant execute on function api.m1_set_role(text, text, text) to service_role;