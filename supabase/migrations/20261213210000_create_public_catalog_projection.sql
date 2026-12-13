-- Cinevo public catalogue projection — additive migration draft.
-- Apply only after both web and Android TV clients have migrated to the
-- server-side playback gateway. This migration deliberately does NOT revoke
-- legacy table access yet; doing so before client cutover would break clients.

begin;

create or replace view public.cinevo_catalog_public
with (security_invoker = true)
as
select
  id,
  title,
  type,
  "typeLabel",
  year,
  duration,
  rating,
  quality,
  genres,
  "isNew",
  "isTrending",
  director,
  "cast",
  poster,
  backdrop,
  synopsis,
  created_at,
  tmdb_id
from public.cinevo_catalog;

comment on view public.cinevo_catalog_public is
  'Public metadata projection. Never includes streamUrl, episodes, stream_sources, or stream validation fields.';

revoke all on table public.cinevo_catalog_public from public;
grant select on table public.cinevo_catalog_public to anon, authenticated;

commit;

-- Required cutover checklist (separate, explicitly approved migration):
-- 1. Confirm web catalogue reads cinevo_catalog_public only.
-- 2. Confirm web playback uses authenticated cinevo playback endpoint.
-- 3. Confirm Android TV catalogue and playback use server endpoints.
-- 4. Confirm admin writes and TV pairing no longer require direct client
--    access to protected tables.
-- 5. Then revoke anon/authenticated SELECT on cinevo_catalog and remove its
--    public SELECT RLS policy. Do not do this before all clients are migrated.
