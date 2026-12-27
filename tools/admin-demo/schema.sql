-- Only resources that hosted Supabase creates before migrations.
create schema extensions;
create role anon;
create role authenticated;
create role service_role;
create schema storage;
create table storage.buckets(id text primary key,name text,public boolean);
create table storage.objects(bucket_id text,name text,created_at timestamptz);
