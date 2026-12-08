revoke execute on function public.rls_auto_enable() from public,anon,authenticated;
revoke execute on all functions in schema findback_private from public,anon,authenticated;
grant usage on schema findback_private to authenticated,service_role;
grant execute on all functions in schema findback_private to service_role;
grant execute on function findback_private.command(text,jsonb),findback_private.snapshot(),findback_private.can_read_media(text),findback_private.cleanup_user(),findback_private.delete_check() to authenticated;
do $permissions$ declare f record;begin
 for f in select p.oid::regprocedure::text as signature from pg_proc p join pg_namespace n on n.oid=p.pronamespace where n.nspname='public' and p.proname like 'findback_%' loop
  execute 'revoke execute on function '||f.signature||' from public,anon,authenticated';
  execute 'grant execute on function '||f.signature||' to service_role';
 end loop;
end $permissions$;
grant execute on function public.findback_command(text,jsonb),public.findback_snapshot(),public.findback_cleanup(),public.findback_delete_check() to authenticated;
