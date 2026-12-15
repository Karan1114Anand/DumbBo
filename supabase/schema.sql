-- DumbBo Moments backend schema (Supabase, Postgres 15). Idempotent: safe to re-run.
-- Run once in Supabase Dashboard > SQL Editor. Contains no secrets.
-- Users are Supabase ANONYMOUS sign-in users: they use the `authenticated` role.

-- ---------------------------------------------------------------- tables
create table if not exists public.profiles (
  user_id    uuid primary key default auth.uid(),
  public_key text not null check (char_length(public_key) between 1 and 64),
  nickname   text not null check (char_length(nickname) between 1 and 20),
  created_at timestamptz not null default now()
);

create table if not exists public.friendships (
  user_id    uuid not null default auth.uid(),
  friend_id  uuid not null,
  created_at timestamptz not null default now(),
  primary key (user_id, friend_id),
  check (user_id <> friend_id)
);
create index if not exists friendships_friend_idx on public.friendships (friend_id);

create table if not exists public.moments (
  id         uuid primary key,
  sender     uuid not null default auth.uid(),
  created_at timestamptz not null default now()
);
create index if not exists moments_sender_idx on public.moments (sender);
create index if not exists moments_created_idx on public.moments (created_at);

create table if not exists public.moment_recipients (
  moment_id   uuid not null references public.moments (id) on delete cascade,
  recipient   uuid not null,
  wrapped_key text not null check (char_length(wrapped_key) between 1 and 512),
  seen_at     timestamptz,
  primary key (moment_id, recipient)
);
create index if not exists moment_recipients_recipient_idx on public.moment_recipients (recipient);

alter table public.profiles          enable row level security;
alter table public.friendships       enable row level security;
alter table public.moments           enable row level security;
alter table public.moment_recipients enable row level security;

-- ---------------------------------------------------------------- helpers
-- SECURITY DEFINER helpers avoid RLS recursion between moments and moment_recipients.
-- They only answer questions about the CALLER (auth.uid()).

-- Mutual friendship (both directions). Caller must be one of the two users.
create or replace function public.is_mutual(a uuid, b uuid)
returns boolean language sql stable security definer set search_path = public as $$
  select auth.uid() is not null
     and auth.uid() in (a, b)
     and exists (select 1 from public.friendships f where f.user_id = a and f.friend_id = b)
     and exists (select 1 from public.friendships f where f.user_id = b and f.friend_id = a);
$$;

create or replace function public.is_moment_sender(m uuid)
returns boolean language sql stable security definer set search_path = public as $$
  select auth.uid() is not null
     and exists (select 1 from public.moments x where x.id = m and x.sender = auth.uid());
$$;

create or replace function public.is_moment_recipient(m uuid)
returns boolean language sql stable security definer set search_path = public as $$
  select auth.uid() is not null
     and exists (select 1 from public.moment_recipients r where r.moment_id = m and r.recipient = auth.uid());
$$;

-- Recipient rows of a moment, only visible to its sender (for the 11 cap: 10 friends + self).
create or replace function public.moment_recipient_count(m uuid)
returns integer language sql stable security definer set search_path = public as $$
  select case when public.is_moment_sender(m)
              then (select count(*)::int from public.moment_recipients r where r.moment_id = m)
              else 0 end;
$$;

-- Storage object path -> moment id. Only accepts <uuid>/<uuid>/(selfie|rear).bin in lowercase;
-- anything else (../, extra segments, odd names) returns null and fails every policy.
create or replace function public.moment_id_from_path(p text)
returns uuid language sql immutable set search_path = public as $$
  select case
    when p ~ '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/(selfie|rear)\.bin$'
    then split_part(p, '/', 2)::uuid
    else null end;
$$;

-- Friend cap: at most 10 friendship rows per user_id (advisory lock closes the race).
create or replace function public.enforce_friend_cap()
returns trigger language plpgsql security definer set search_path = public as $$
begin
  perform pg_advisory_xact_lock(hashtext('friend_cap:' || new.user_id::text));
  if (select count(*) from public.friendships f where f.user_id = new.user_id) >= 10 then
    raise exception 'friend limit (10) reached' using errcode = 'check_violation';
  end if;
  return new;
end $$;

drop trigger if exists friendships_cap on public.friendships;
create trigger friendships_cap before insert on public.friendships
  for each row execute function public.enforce_friend_cap();

-- Recipient marks a moment seen. The only write path to moment_recipients by a recipient.
create or replace function public.mark_seen(p_moment uuid)
returns void language sql security definer set search_path = public as $$
  update public.moment_recipients
     set seen_at = coalesce(seen_at, now())
   where moment_id = p_moment and recipient = auth.uid();
$$;

-- Hourly cleanup (run by pg_cron as postgres; not callable by API roles).
create or replace function public.dumbbo_cleanup()
returns void language sql security definer set search_path = public as $$
  delete from public.moments m
   where m.created_at < now() - interval '7 days'
      or (m.created_at < now() - interval '24 hours'
          and not exists (select 1 from public.moment_recipients r
                           where r.moment_id = m.id
                             and r.recipient <> m.sender
                             and r.seen_at is null));
$$;

-- ---------------------------------------------------------------- grants
revoke all on public.profiles, public.friendships, public.moments, public.moment_recipients from anon, public;
revoke all on public.profiles, public.friendships, public.moments, public.moment_recipients from authenticated;
grant select, insert, update on public.profiles          to authenticated;
grant select, insert, delete on public.friendships       to authenticated;
grant select, insert, delete on public.moments           to authenticated;
grant select, insert, delete on public.moment_recipients to authenticated;

revoke all on function public.is_mutual(uuid, uuid)            from public, anon;
revoke all on function public.is_moment_sender(uuid)           from public, anon;
revoke all on function public.is_moment_recipient(uuid)        from public, anon;
revoke all on function public.moment_recipient_count(uuid)     from public, anon;
revoke all on function public.moment_id_from_path(text)        from public, anon;
revoke all on function public.enforce_friend_cap()             from public, anon, authenticated;
revoke all on function public.mark_seen(uuid)                  from public, anon;
revoke all on function public.dumbbo_cleanup()                 from public, anon, authenticated;
grant execute on function public.is_mutual(uuid, uuid)         to authenticated;
grant execute on function public.is_moment_sender(uuid)        to authenticated;
grant execute on function public.is_moment_recipient(uuid)     to authenticated;
grant execute on function public.moment_recipient_count(uuid)  to authenticated;
grant execute on function public.moment_id_from_path(text)     to authenticated;
grant execute on function public.mark_seen(uuid)               to authenticated;

-- ---------------------------------------------------------------- policies: profiles
drop policy if exists profiles_select on public.profiles;
create policy profiles_select on public.profiles for select to authenticated using (
  user_id = auth.uid()
  or exists (select 1 from public.friendships f where f.user_id = auth.uid() and f.friend_id = profiles.user_id)
  or exists (select 1 from public.friendships f where f.friend_id = auth.uid() and f.user_id = profiles.user_id)
);
drop policy if exists profiles_insert on public.profiles;
create policy profiles_insert on public.profiles for insert to authenticated
  with check (user_id = auth.uid());
drop policy if exists profiles_update on public.profiles;
create policy profiles_update on public.profiles for update to authenticated
  using (user_id = auth.uid()) with check (user_id = auth.uid());

-- ---------------------------------------------------------------- policies: friendships
drop policy if exists friendships_select on public.friendships;
create policy friendships_select on public.friendships for select to authenticated
  using (user_id = auth.uid() or friend_id = auth.uid());
drop policy if exists friendships_insert on public.friendships;
create policy friendships_insert on public.friendships for insert to authenticated
  with check (user_id = auth.uid());
drop policy if exists friendships_delete on public.friendships;
create policy friendships_delete on public.friendships for delete to authenticated
  using (user_id = auth.uid() or friend_id = auth.uid());

-- ---------------------------------------------------------------- policies: moments
drop policy if exists moments_select on public.moments;
create policy moments_select on public.moments for select to authenticated
  using (sender = auth.uid() or public.is_moment_recipient(id));
drop policy if exists moments_insert on public.moments;
create policy moments_insert on public.moments for insert to authenticated
  with check (sender = auth.uid());
drop policy if exists moments_delete on public.moments;
create policy moments_delete on public.moments for delete to authenticated
  using (sender = auth.uid());

-- ---------------------------------------------------------------- policies: moment_recipients
drop policy if exists moment_recipients_select on public.moment_recipients;
create policy moment_recipients_select on public.moment_recipients for select to authenticated
  using (recipient = auth.uid() or public.is_moment_sender(moment_id));
drop policy if exists moment_recipients_insert on public.moment_recipients;
create policy moment_recipients_insert on public.moment_recipients for insert to authenticated
  with check (
    public.is_moment_sender(moment_id)
    and (recipient = auth.uid() or public.is_mutual(auth.uid(), recipient))
    and public.moment_recipient_count(moment_id) < 11   -- 10 friends + the sender's own row
    and seen_at is null
  );
drop policy if exists moment_recipients_delete on public.moment_recipients;
create policy moment_recipients_delete on public.moment_recipients for delete to authenticated
  using (public.is_moment_sender(moment_id));
-- Deliberately NO update policy and no UPDATE grant: seen_at changes only via mark_seen().

-- ---------------------------------------------------------------- storage
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('moments', 'moments', false, 1048576, array['application/octet-stream'])
on conflict (id) do update
  set public = false, file_size_limit = 1048576, allowed_mime_types = array['application/octet-stream'];

-- Object path: <sender_uid>/<moment_id>/selfie.bin | rear.bin
drop policy if exists moments_obj_insert on storage.objects;
create policy moments_obj_insert on storage.objects for insert to authenticated with check (
  bucket_id = 'moments'
  and public.moment_id_from_path(name) is not null
  and (storage.foldername(name))[1] = auth.uid()::text
  and public.is_moment_sender(public.moment_id_from_path(name))
);
drop policy if exists moments_obj_select on storage.objects;
create policy moments_obj_select on storage.objects for select to authenticated using (
  bucket_id = 'moments'
  and public.moment_id_from_path(name) is not null
  and (
    (storage.foldername(name))[1] = auth.uid()::text
    or public.is_moment_recipient(public.moment_id_from_path(name))
  )
);
drop policy if exists moments_obj_delete on storage.objects;
create policy moments_obj_delete on storage.objects for delete to authenticated using (
  bucket_id = 'moments'
  and (storage.foldername(name))[1] = auth.uid()::text
);
-- No update policy: objects are immutable (upload with upsert=false).
