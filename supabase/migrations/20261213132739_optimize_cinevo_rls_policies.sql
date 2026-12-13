drop policy if exists cinevo_catalog_admin_write on public.cinevo_catalog;
drop policy if exists cinevo_banners_admin_write on public.cinevo_banners;
drop policy if exists cinevo_members_admin_update on public.cinevo_members;
drop policy if exists cinevo_members_update_self_basic on public.cinevo_members;

create policy cinevo_catalog_admin_insert
  on public.cinevo_catalog for insert to authenticated
  with check ((select auth.uid()) = any (array[
    'a053f01c-aeb5-4a94-8295-317e13ca7cb8'::uuid,
    '15cb1096-58af-4538-ac08-f46908b28488'::uuid
  ]));

create policy cinevo_catalog_admin_update
  on public.cinevo_catalog for update to authenticated
  using ((select auth.uid()) = any (array[
    'a053f01c-aeb5-4a94-8295-317e13ca7cb8'::uuid,
    '15cb1096-58af-4538-ac08-f46908b28488'::uuid
  ]))
  with check ((select auth.uid()) = any (array[
    'a053f01c-aeb5-4a94-8295-317e13ca7cb8'::uuid,
    '15cb1096-58af-4538-ac08-f46908b28488'::uuid
  ]));

create policy cinevo_catalog_admin_delete
  on public.cinevo_catalog for delete to authenticated
  using ((select auth.uid()) = any (array[
    'a053f01c-aeb5-4a94-8295-317e13ca7cb8'::uuid,
    '15cb1096-58af-4538-ac08-f46908b28488'::uuid
  ]));

create policy cinevo_banners_admin_insert
  on public.cinevo_banners for insert to authenticated
  with check ((select auth.uid()) = any (array[
    'a053f01c-aeb5-4a94-8295-317e13ca7cb8'::uuid,
    '15cb1096-58af-4538-ac08-f46908b28488'::uuid
  ]));

create policy cinevo_banners_admin_update
  on public.cinevo_banners for update to authenticated
  using ((select auth.uid()) = any (array[
    'a053f01c-aeb5-4a94-8295-317e13ca7cb8'::uuid,
    '15cb1096-58af-4538-ac08-f46908b28488'::uuid
  ]))
  with check ((select auth.uid()) = any (array[
    'a053f01c-aeb5-4a94-8295-317e13ca7cb8'::uuid,
    '15cb1096-58af-4538-ac08-f46908b28488'::uuid
  ]));

create policy cinevo_banners_admin_delete
  on public.cinevo_banners for delete to authenticated
  using ((select auth.uid()) = any (array[
    'a053f01c-aeb5-4a94-8295-317e13ca7cb8'::uuid,
    '15cb1096-58af-4538-ac08-f46908b28488'::uuid
  ]));

create policy cinevo_members_update_self_or_admin
  on public.cinevo_members for update to authenticated
  using (
    lower(email) = lower(coalesce((select auth.jwt()) ->> 'email', ''))
    or (select auth.uid()) = any (array[
      'a053f01c-aeb5-4a94-8295-317e13ca7cb8'::uuid,
      '15cb1096-58af-4538-ac08-f46908b28488'::uuid
    ])
  )
  with check (
    (select auth.uid()) = any (array[
      'a053f01c-aeb5-4a94-8295-317e13ca7cb8'::uuid,
      '15cb1096-58af-4538-ac08-f46908b28488'::uuid
    ])
    or (
      lower(email) = lower(coalesce((select auth.jwt()) ->> 'email', ''))
      and coalesce(role, 'member') = 'member'
      and coalesce(plan, 'free') = 'free'
    )
  );

drop policy if exists cinevo_members_read_self_or_admin on public.cinevo_members;
create policy cinevo_members_read_self_or_admin
  on public.cinevo_members for select to authenticated
  using (
    lower(email) = lower(coalesce((select auth.jwt()) ->> 'email', ''))
    or (select auth.uid()) = any (array[
      'a053f01c-aeb5-4a94-8295-317e13ca7cb8'::uuid,
      '15cb1096-58af-4538-ac08-f46908b28488'::uuid
    ])
  );

drop policy if exists cinevo_members_insert_self_basic on public.cinevo_members;
create policy cinevo_members_insert_self_basic
  on public.cinevo_members for insert to authenticated
  with check (
    lower(email) = lower(coalesce((select auth.jwt()) ->> 'email', ''))
    and coalesce(role, 'member') = 'member'
    and coalesce(plan, 'free') = 'free'
  );
