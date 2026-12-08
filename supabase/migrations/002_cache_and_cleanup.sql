create table if not exists findback_private.ai_cache(key text primary key, result jsonb not null, expires_at timestamptz not null);
alter table findback_private.ai_cache enable row level security;
revoke all on findback_private.ai_cache from public,anon,authenticated;
grant all on findback_private.ai_cache to service_role;
create policy server_only on findback_private.ai_cache for all to service_role using(true) with check(true);
create policy server_only on findback_private.usage for all to service_role using(true) with check(true);
