begin;

-- Keep RLS active and remove every permissive legacy policy first.
drop policy if exists "Allow all cinevo_banners" on public.cinevo_banners;
drop policy if exists "Allow all cinevo_catalog" on public.cinevo_catalog;
drop policy if exists "Allow delete cinevo_catalog" on public.cinevo_catalog;
drop policy if exists "Lecture publique" on public.cinevo_catalog;
drop policy if exists "cinevo_catalog_insert_authorized" on public.cinevo_catalog;
drop policy if exists "cinevo_catalog_update_authorized" on public.cinevo_catalog;

drop policy if exists "Allow anon delete members" on public.cinevo_members;
drop policy if exists "Allow anon insert members" on public.cinevo_members;
drop policy if exists "Allow anon read members" on public.cinevo_members;
drop policy if exists "Allow anon update members" on public.cinevo_members;

drop policy if exists "Allow all anon tv codes" on public.cinevo_tv_codes;

create policy cinevo_catalog_public_read
  on public.cinevo_catalog for select to anon, authenticated
  using (true);

create policy cinevo_catalog_admin_write
  on public.cinevo_catalog for all to authenticated
  using (auth.uid() = any (array[
    'a053f01c-aeb5-4a94-8295-317e13ca7cb8'::uuid,
    '15cb1096-58af-4538-ac08-f46908b28488'::uuid
  ]))
  with check (auth.uid() = any (array[
    'a053f01c-aeb5-4a94-8295-317e13ca7cb8'::uuid,
    '15cb1096-58af-4538-ac08-f46908b28488'::uuid
  ]));

create policy cinevo_banners_public_read
  on public.cinevo_banners for select to anon, authenticated
  using (true);

create policy cinevo_banners_admin_write
  on public.cinevo_banners for all to authenticated
  using (auth.uid() = any (array[
    'a053f01c-aeb5-4a94-8295-317e13ca7cb8'::uuid,
    '15cb1096-58af-4538-ac08-f46908b28488'::uuid
  ]))
  with check (auth.uid() = any (array[
    'a053f01c-aeb5-4a94-8295-317e13ca7cb8'::uuid,
    '15cb1096-58af-4538-ac08-f46908b28488'::uuid
  ]));

create policy cinevo_members_read_self_or_admin
  on public.cinevo_members for select to authenticated
  using (
    lower(email) = lower(coalesce(auth.jwt() ->> 'email', ''))
    or auth.uid() = any (array[
      'a053f01c-aeb5-4a94-8295-317e13ca7cb8'::uuid,
      '15cb1096-58af-4538-ac08-f46908b28488'::uuid
    ])
  );

create policy cinevo_members_insert_self_basic
  on public.cinevo_members for insert to authenticated
  with check (
    lower(email) = lower(coalesce(auth.jwt() ->> 'email', ''))
    and coalesce(role, 'member') = 'member'
    and coalesce(plan, 'free') = 'free'
  );

create policy cinevo_members_admin_update
  on public.cinevo_members for update to authenticated
  using (auth.uid() = any (array[
    'a053f01c-aeb5-4a94-8295-317e13ca7cb8'::uuid,
    '15cb1096-58af-4538-ac08-f46908b28488'::uuid
  ]))
  with check (auth.uid() = any (array[
    'a053f01c-aeb5-4a94-8295-317e13ca7cb8'::uuid,
    '15cb1096-58af-4538-ac08-f46908b28488'::uuid
  ]));

-- TV code pairing stays closed until a server-verified pairing endpoint is deployed.
revoke all on table public.cinevo_tv_codes from anon, authenticated;

revoke all on table public.cinevo_catalog from anon, authenticated;
grant select on table public.cinevo_catalog to anon, authenticated;
grant insert, update, delete on table public.cinevo_catalog to authenticated;

revoke all on table public.cinevo_banners from anon, authenticated;
grant select on table public.cinevo_banners to anon, authenticated;
grant insert, update, delete on table public.cinevo_banners to authenticated;

revoke all on table public.cinevo_members from anon, authenticated;
grant select, insert, update on table public.cinevo_members to authenticated;

revoke all on table public.cinevo_catalog_backup_20261211 from anon, authenticated;

revoke truncate on all tables in schema public from anon, authenticated;
revoke execute on function public.rls_auto_enable() from public, anon, authenticated;

commit;
