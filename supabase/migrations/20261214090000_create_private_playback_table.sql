-- Cinevo playback isolation — additive phase 1
-- DRAFT ONLY: do not apply to production until the web and Android TV migration is ready.
-- Keeps the existing catalog columns intact so current clients continue to work.

begin;

create table if not exists public.cinevo_playback (
  catalog_id text primary key
    references public.cinevo_catalog(id) on delete cascade,
  playback_data jsonb not null default '{}'::jsonb,
  updated_at timestamptz not null default now()
);

comment on table public.cinevo_playback is
  'Private playback payload for Cinevo. Accessed only by trusted server-side code.';

alter table public.cinevo_playback enable row level security;

-- No anon/authenticated policies are intentionally created: RLS denies direct client access.
revoke all on table public.cinevo_playback from public, anon, authenticated;
grant all on table public.cinevo_playback to service_role;

-- Copy only columns confirmed to exist in the live catalog schema.
-- Existing catalog rows and columns are not modified by this backfill.
insert into public.cinevo_playback (catalog_id, playback_data)
select
  c.id,
  jsonb_build_object(
    'streamUrl', c."streamUrl",
    'episodes', c.episodes,
    'stream_format', c.stream_format,
    'stream_status', c.stream_status,
    'stream_sources', c.stream_sources,
    'force_validation', c.force_validation
  )
from public.cinevo_catalog as c
where
  c."streamUrl" is not null
  or c.episodes <> '[]'::jsonb
  or c.stream_format is not null
  or c.stream_status is not null
  or c.stream_sources is not null
  or c.force_validation is true
on conflict (catalog_id) do nothing;

commit;

-- Validation after applying in a disposable/staging project:
-- select count(*) from public.cinevo_catalog;
-- select count(*) from public.cinevo_playback;
-- select catalog_id from public.cinevo_playback
-- except select id from public.cinevo_catalog;
-- Expected: zero rows from the final query.
--
-- Do not drop or null the legacy playback columns in this phase.
-- A later migration may remove them only after web, TV, admin and pairing
-- clients use a server-side playback endpoint and acceptance tests pass.
