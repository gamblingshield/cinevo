create policy cinevo_members_update_self_basic
  on public.cinevo_members for update to authenticated
  using (lower(email) = lower(coalesce(auth.jwt() ->> 'email', '')))
  with check (
    lower(email) = lower(coalesce(auth.jwt() ->> 'email', ''))
    and coalesce(role, 'member') = 'member'
    and coalesce(plan, 'free') = 'free'
  );
