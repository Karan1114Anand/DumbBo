-- DumbBo usage stats. Idempotent: safe to re-run. Independent of schema.sql. Contains no secrets.
--
-- HOW TO RUN (once, project owner): Supabase Dashboard > SQL Editor > New query > paste this file > Run.
--
-- HOW TO VIEW (same SQL Editor):
--   select * from public.usage_stats order by day desc limit 30;
--
--   new_installs      installs seen for the first time that day
--   total_installs    all installs seen up to and including that day
--   daily_active      installs that reported that day
--   returning_active  of those, installs first seen on an earlier day
--   moments_sent / moments_received   totals for that day
--
-- A day is the phone's local date. Uninstalls are not seen. The app's key is public, so someone
-- determined could send fake counts.

create table if not exists public.usage_days (
  install_id  uuid    not null,
  day         date    not null,
  app_version text    not null check (char_length(app_version) between 1 and 32),
  sent        integer not null check (sent between 0 and 1000),
  received    integer not null check (received between 0 and 1000),
  primary key (install_id, day)
);
create index if not exists usage_days_day_idx on public.usage_days (day);

-- No policies: the app can neither read nor write the table, only call report_usage.
alter table public.usage_days enable row level security;
revoke all on public.usage_days from public, anon, authenticated;

-- Running totals for one day: the greatest value wins, so a repeated report never double counts.
create or replace function public.report_usage(
  p_install_id uuid, p_day date, p_app_version text, p_sent integer, p_received integer)
returns void language plpgsql security definer set search_path = public as $$
declare
  today date := (now() at time zone 'utc')::date;
begin
  if p_install_id is null or p_day is null or p_app_version is null or p_sent is null or p_received is null
     or p_day < today - 30 or p_day > today + 1   -- +1: phones ahead of UTC
     or char_length(p_app_version) not between 1 and 32
     or p_sent not between 0 and 1000 or p_received not between 0 and 1000 then
    raise exception 'invalid usage report';       -- HTTP 400: the app drops that day
  end if;

  insert into public.usage_days as u (install_id, day, app_version, sent, received)
  values (p_install_id, p_day, p_app_version, p_sent, p_received)
  on conflict (install_id, day) do update
    set app_version = excluded.app_version,
        sent        = greatest(u.sent, excluded.sent),
        received    = greatest(u.received, excluded.received);
end;
$$;

revoke all on function public.report_usage(uuid, date, text, integer, integer) from public;
grant execute on function public.report_usage(uuid, date, text, integer, integer) to anon, authenticated;

create or replace view public.usage_stats with (security_invoker = true) as
with d as (
  select u.day, u.sent, u.received,
         u.day = min(u.day) over (partition by u.install_id) as is_new
  from public.usage_days u
)
select day,
       count(*) filter (where is_new)                                 as new_installs,
       (sum(count(*) filter (where is_new)) over (order by day))::bigint as total_installs,
       count(*)                                                       as daily_active,
       count(*) filter (where not is_new)                             as returning_active,
       sum(sent)                                                      as moments_sent,
       sum(received)                                                  as moments_received
from d
group by day;

-- Supabase grants new views to the API roles by default.
revoke all on public.usage_stats from public, anon, authenticated;
