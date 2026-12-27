-- Run in the Supabase SQL editor after deploying dispatch. Enable Cron and pg_net first.
-- Create these Vault secrets through the dashboard, never in source files.
-- treeguard_dispatch_url = https://<project-ref>.supabase.co/functions/v1/dispatch
-- treeguard_dispatch_secret = the Edge Function's DISPATCH_SECRET
do $$
begin
 if not exists(select from vault.decrypted_secrets where name='treeguard_dispatch_url'
    and decrypted_secret ~ '^https://[a-z0-9]+[.]supabase[.]co/functions/v1/dispatch$')
    or not exists(select from vault.decrypted_secrets where name='treeguard_dispatch_secret' and length(decrypted_secret)>=32)
 then raise exception 'Missing dispatch URL or secret'; end if;
end $$;

select cron.schedule('treeguard-dispatch','* * * * *',$job$
 select net.http_post(
    url:=(select decrypted_secret from vault.decrypted_secrets where name='treeguard_dispatch_url'),
    headers:=jsonb_build_object('Content-Type','application/json','Authorization','Bearer '||
        (select decrypted_secret from vault.decrypted_secrets where name='treeguard_dispatch_secret')),
    body:='{}'::jsonb, timeout_milliseconds:=60000
 );
$job$);
