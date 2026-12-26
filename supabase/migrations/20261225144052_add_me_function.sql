create schema if not exists api;

-- Creates the user's profile on first login and returns their row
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
    'broadcast_enabled', p.broadcast_enabled
  )
  into result
  from treeguard.profiles p
  where p.uid = actor;

  return result;
end;
$$;

revoke all on function api.m1_me(text) from public, anon, authenticated;
grant usage on schema api to service_role;
grant execute on function api.m1_me(text) to service_role;