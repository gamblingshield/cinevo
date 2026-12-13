drop policy if exists cinevo_tv_codes_deny_all on public.cinevo_tv_codes;
create policy cinevo_tv_codes_deny_all
  on public.cinevo_tv_codes for all to anon, authenticated
  using (false)
  with check (false);

drop policy if exists cinevo_catalog_backup_deny_all on public.cinevo_catalog_backup_20261211;
create policy cinevo_catalog_backup_deny_all
  on public.cinevo_catalog_backup_20261211 for all to anon, authenticated
  using (false)
  with check (false);
