alter function public.detect_cinevo_stream_format()
  set search_path = pg_catalog, public;

alter function public.get_cinevo_stream(text, text)
  set search_path = pg_catalog, public;

alter function public.sync_cinevo_stream_sources()
  set search_path = pg_catalog, public;
