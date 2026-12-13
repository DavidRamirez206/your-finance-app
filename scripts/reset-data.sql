-- Deletes every user's data and keeps the structure and the catalogs (currencies, rates, account and
-- transaction types, payment methods, notification types, card kinds, icons, default categories).
-- Run by hand only, never by a deployment or a test of the app. See the backend README, "Resetting data".
--
-- It refuses to run unless, in the same session, this was set first:
--   set yfa.confirm_reset = 'delete every user';
-- It runs in one transaction: either everything is deleted or nothing is. Running it again deletes nothing more.
-- Profile photos in Supabase Storage and the accounts of Firebase Authentication are deleted apart (README).

begin;

do $$
declare
  r record;
  kept constant text[] := array['currency', 'exchange_rate', 'account_type', 'transaction_type', 'payment_method',
                                'notification_type', 'card_kind', 'icon_catalog', 'default_category'];
  emptied text := '';
begin
  if coalesce(current_setting('yfa.confirm_reset', true), '') <> 'delete every user' then
    raise exception 'reset refused: run  set yfa.confirm_reset = ''delete every user'';  first, in this same session';
  end if;
  for r in select tablename from pg_tables where schemaname = 'app' and tablename <> all (kept) order by tablename loop
    emptied := emptied || case when emptied = '' then '' else ', ' end || format('app.%I', r.tablename);
  end loop;
  if emptied <> '' then
    execute 'truncate ' || emptied || ' restart identity cascade';
  end if;
  raise notice 'every user''s data deleted; catalogs kept: %', array_to_string(kept, ', ');
end $$;

-- The confirmation lasts only for this run.
reset yfa.confirm_reset;

commit;
