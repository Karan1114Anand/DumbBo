-- DumbBo Moments backend schema (Supabase, Postgres 15). Idempotent: safe to re-run.
-- Run once in Supabase Dashboard > SQL Editor. Contains no secrets.
-- Users sign in with email + password or Google and use the `authenticated` role. Older installs may still hold
-- ANONYMOUS sessions (also `authenticated`); they get none of the profile, friend-request or group features.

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

-- Accounts (added later: nullable so old rows survive; save_profile() always fills them).
alter table public.profiles add column if not exists username   text;
alter table public.profiles add column if not exists phone      text;
alter table public.profiles add column if not exists email      text;
alter table public.profiles add column if not exists searchable boolean not null default true;
alter table public.profiles drop constraint if exists profiles_username_check;
alter table public.profiles add constraint profiles_username_check check (username ~ '^[a-z0-9_.]{3,20}$');
alter table public.profiles drop constraint if exists profiles_phone_check;
alter table public.profiles add constraint profiles_phone_check check (phone ~ '^[+]?[0-9]{6,15}$');
create unique index if not exists profiles_username_key on public.profiles (username);
create index if not exists profiles_email_idx on public.profiles (email);
create index if not exists profiles_phone_idx on public.profiles (phone);

create table if not exists public.friend_requests (
  from_id    uuid not null references auth.users (id) on delete cascade,
  to_id      uuid not null references auth.users (id) on delete cascade,
  created_at timestamptz not null default now(),
  primary key (from_id, to_id),
  check (from_id <> to_id)
);
create index if not exists friend_requests_to_idx on public.friend_requests (to_id);

create table if not exists public.groups (
  id         uuid primary key default gen_random_uuid(),
  name       text not null check (char_length(name) between 1 and 30),
  admin_id   uuid not null,
  created_at timestamptz not null default now()
);

create table if not exists public.group_members (
  group_id  uuid not null references public.groups (id) on delete cascade,
  user_id   uuid not null references auth.users (id) on delete cascade,
  joined_at timestamptz not null default clock_timestamp(),
  primary key (group_id, user_id)
);
create index if not exists group_members_user_idx on public.group_members (user_id);

alter table public.moments add column if not exists group_id uuid references public.groups (id) on delete set null;

create table if not exists public.search_log (
  user_id uuid not null,
  at      timestamptz not null default now()
);
create index if not exists search_log_idx on public.search_log (user_id, at);

-- Old friend-code adds left one-sided rows. They become pending requests (friendships are now always pairs).
insert into public.friend_requests (from_id, to_id)
  select f.user_id, f.friend_id from public.friendships f
   where not exists (select 1 from public.friendships r where r.user_id = f.friend_id and r.friend_id = f.user_id)
     and exists (select 1 from auth.users u where u.id = f.user_id)
     and exists (select 1 from auth.users u where u.id = f.friend_id)
  on conflict do nothing;
delete from public.friendships f
 where not exists (select 1 from public.friendships r where r.user_id = f.friend_id and r.friend_id = f.user_id);

alter table public.friend_requests  enable row level security;
alter table public.groups           enable row level security;
alter table public.group_members    enable row level security;
alter table public.search_log       enable row level security;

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

-- True for a signed-in user who is not anonymous.
create or replace function public.is_full_user()
returns boolean language sql stable set search_path = public as $$
  select auth.uid() is not null and not coalesce((auth.jwt() ->> 'is_anonymous')::boolean, false);
$$;

create or replace function public.is_group_member(g uuid, u uuid)
returns boolean language sql stable security definer set search_path = public as $$
  select auth.uid() is not null
     and exists (select 1 from public.group_members x where x.group_id = g and x.user_id = auth.uid())
     and exists (select 1 from public.group_members x where x.group_id = g and x.user_id = u);
$$;

-- May the caller add [r] as a recipient of their moment [m]? Friends moment: mutual friends. Group moment:
-- sender and recipient are both members.
create or replace function public.can_receive(m uuid, r uuid)
returns boolean language sql stable security definer set search_path = public as $$
  select public.is_moment_sender(m) and (
    r = auth.uid()
    or exists (select 1 from public.moments x where x.id = m and (
         (x.group_id is null and public.is_mutual(auth.uid(), r))
         or (x.group_id is not null and public.is_group_member(x.group_id, r))))
  );
$$;

-- Recipient rows of a moment, only visible to its sender (for the 26 cap: 25 friends + self).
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

-- Friend cap: at most 25 friendship rows per user_id (advisory lock closes the race). Backstop: the RPCs
-- below are the only writers and check both users first.
create or replace function public.enforce_friend_cap()
returns trigger language plpgsql security definer set search_path = public as $$
begin
  perform pg_advisory_xact_lock(hashtext('friend_cap:' || new.user_id::text));
  if (select count(*) from public.friendships f where f.user_id = new.user_id) >= 25 then
    raise exception 'friend_limit';
  end if;
  return new;
end $$;

drop trigger if exists friendships_cap on public.friendships;
create trigger friendships_cap before insert on public.friendships
  for each row execute function public.enforce_friend_cap();

-- A bulk insert cannot slip past the recipient cap.
create or replace function public.enforce_recipient_cap()
returns trigger language plpgsql security definer set search_path = public as $$
begin
  if (select count(*) from public.moment_recipients r where r.moment_id = new.moment_id) > 26 then
    raise exception 'recipient_limit';
  end if;
  return new;
end $$;

drop trigger if exists moment_recipients_cap on public.moment_recipients;
create trigger moment_recipients_cap after insert on public.moment_recipients
  for each row execute function public.enforce_recipient_cap();

-- When a member goes (leave, removal, deleted user): empty group is deleted, else the oldest member takes over
-- a vacated admin seat.
create or replace function public.after_group_member_removed()
returns trigger language plpgsql security definer set search_path = public as $$
declare next_admin uuid;
begin
  select user_id into next_admin from public.group_members
   where group_id = old.group_id order by joined_at, user_id limit 1;
  if next_admin is null then
    delete from public.groups where id = old.group_id;
  else
    update public.groups set admin_id = next_admin where id = old.group_id and admin_id = old.user_id;
  end if;
  return old;
end $$;

drop trigger if exists group_members_removed on public.group_members;
create trigger group_members_removed after delete on public.group_members
  for each row execute function public.after_group_member_removed();

-- ---------------------------------------------------------------- RPCs: internal helpers (no API role)
create or replace function public.require_full_user()
returns uuid language plpgsql stable set search_path = public as $$
begin
  if not public.is_full_user() then raise exception 'not_allowed' using errcode = '42501'; end if;
  return auth.uid();
end $$;

-- Serialises everything that changes the relationship or friend count of two users (fixed order: no deadlock).
create or replace function public.lock_users(a uuid, b uuid)
returns void language plpgsql set search_path = public as $$
begin
  perform pg_advisory_xact_lock(hashtext('user:' || least(a, b)::text));
  perform pg_advisory_xact_lock(hashtext('user:' || greatest(a, b)::text));
end $$;

-- Writes both friendship rows in one transaction, or nothing. Call only with lock_users() held.
create or replace function public.make_friends(a uuid, b uuid)
returns void language plpgsql security definer set search_path = public as $$
begin
  if not exists (select 1 from public.friendships where user_id = a and friend_id = b) then
    if (select count(*) from public.friendships where user_id = a) >= 25
       or (select count(*) from public.friendships where user_id = b) >= 25 then
      raise exception 'friend_limit';
    end if;
    insert into public.friendships (user_id, friend_id) values (a, b), (b, a) on conflict do nothing;
  end if;
  delete from public.friend_requests where (from_id = a and to_id = b) or (from_id = b and to_id = a);
end $$;

-- ---------------------------------------------------------------- RPCs: profile
-- Returned user rows carry only id, username, name and public key: never phone or email of another user.
create or replace function public.my_profile()
returns table (user_id uuid, username text, name text, phone text, email text, searchable boolean, public_key text)
language sql stable security definer set search_path = public as $$
  select p.user_id, p.username, p.nickname, p.phone, p.email, p.searchable, p.public_key
    from public.profiles p
   where p.user_id = auth.uid() and p.username is not null and public.is_full_user();
$$;

create or replace function public.username_available(p_username text)
returns boolean language plpgsql stable security definer set search_path = public as $$
declare me uuid := public.require_full_user();
begin
  return p_username ~ '^[a-z0-9_.]{3,20}$'
     and not exists (select 1 from public.profiles where username = p_username and user_id <> me);
end $$;

-- The email is copied from auth.users here; the client cannot choose it. A taken username fails with 23505.
create or replace function public.save_profile(p_username text, p_name text, p_phone text, p_searchable boolean, p_public_key text)
returns void language plpgsql security definer set search_path = public as $$
declare me uuid := public.require_full_user();
        mail text;
begin
  select lower(u.email) into mail from auth.users u where u.id = me;
  insert into public.profiles (user_id, username, nickname, phone, email, searchable, public_key)
  values (me, p_username, p_name, p_phone, mail, coalesce(p_searchable, true), p_public_key)
  on conflict (user_id) do update
    set username = excluded.username, nickname = excluded.nickname, phone = excluded.phone,
        email = excluded.email, searchable = excluded.searchable, public_key = excluded.public_key;
end $$;

create or replace function public.set_public_key(p_public_key text)
returns void language plpgsql security definer set search_path = public as $$
declare me uuid := public.require_full_user();
begin
  update public.profiles set public_key = p_public_key where user_id = me;
end $$;

-- Exact match on username, email or phone. Honours `searchable`, excludes the caller, rate limited (HTTP 429).
create or replace function public.search_user(p_query text)
returns table (user_id uuid, username text, name text, public_key text)
language plpgsql security definer set search_path = public as $$
#variable_conflict use_column
declare me uuid := public.require_full_user();
        q text := lower(btrim(p_query));
begin
  perform pg_advisory_xact_lock(hashtext('search:' || me::text));
  delete from public.search_log s where s.user_id = me and s.at < now() - interval '1 hour';
  if (select count(*) from public.search_log s where s.user_id = me) >= 100
     or (select count(*) from public.search_log s where s.user_id = me and s.at > now() - interval '1 minute') >= 20 then
    raise exception 'rate_limited' using errcode = 'PT429';
  end if;
  insert into public.search_log (user_id) values (me);
  return query
    select p.user_id, p.username, p.nickname, p.public_key from public.profiles p
     where p.searchable and p.user_id <> me and p.username is not null
       and (p.username = ltrim(q, '@') or p.email = q or p.phone = regexp_replace(q, '[ ().-]', '', 'g'))
     limit 5;
end $$;

-- ---------------------------------------------------------------- RPCs: friend requests
-- Returns 'sent', 'accepted' (they had already asked) or 'friends'.
create or replace function public.send_request(p_user uuid)
returns text language plpgsql security definer set search_path = public as $$
declare me uuid := public.require_full_user();
begin
  if p_user = me
     or not exists (select 1 from public.profiles where user_id = me and username is not null)
     or not exists (select 1 from public.profiles where user_id = p_user and username is not null) then
    raise exception 'not_allowed';
  end if;
  perform public.lock_users(me, p_user);
  if exists (select 1 from public.friendships where user_id = me and friend_id = p_user) then return 'friends'; end if;
  if exists (select 1 from public.friend_requests where from_id = p_user and to_id = me) then
    perform public.make_friends(me, p_user);
    return 'accepted';
  end if;
  if (select count(*) from public.friendships where user_id = me) >= 25
     or (select count(*) from public.friendships where user_id = p_user) >= 25 then
    raise exception 'friend_limit';
  end if;
  if (select count(*) from public.friend_requests where from_id = me) >= 50 then
    raise exception 'rate_limited' using errcode = 'PT429';
  end if;
  insert into public.friend_requests (from_id, to_id) values (me, p_user) on conflict do nothing;
  return 'sent';
end $$;

create or replace function public.accept_request(p_user uuid)
returns void language plpgsql security definer set search_path = public as $$
declare me uuid := public.require_full_user();
begin
  perform public.lock_users(me, p_user);
  if not exists (select 1 from public.friend_requests where from_id = p_user and to_id = me) then
    if exists (select 1 from public.friendships where user_id = me and friend_id = p_user) then return; end if;
    raise exception 'no_request';
  end if;
  perform public.make_friends(me, p_user);
end $$;

create or replace function public.cancel_request(p_user uuid)
returns void language plpgsql security definer set search_path = public as $$
declare me uuid := public.require_full_user();
begin
  delete from public.friend_requests where from_id = me and to_id = p_user;
end $$;

create or replace function public.decline_request(p_user uuid)
returns void language plpgsql security definer set search_path = public as $$
declare me uuid := public.require_full_user();
begin
  delete from public.friend_requests where from_id = p_user and to_id = me;
end $$;

create or replace function public.remove_friend(p_user uuid)
returns void language plpgsql security definer set search_path = public as $$
declare me uuid := public.require_full_user();
begin
  perform public.lock_users(me, p_user);
  delete from public.friendships where (user_id = me and friend_id = p_user) or (user_id = p_user and friend_id = me);
  delete from public.friend_requests where (from_id = me and to_id = p_user) or (from_id = p_user and to_id = me);
end $$;

create or replace function public.my_friends()
returns table (user_id uuid, username text, name text, public_key text)
language sql stable security definer set search_path = public as $$
  select p.user_id, p.username, p.nickname, p.public_key
    from public.friendships f
    join public.friendships back on back.user_id = f.friend_id and back.friend_id = f.user_id
    join public.profiles p on p.user_id = f.friend_id
   where f.user_id = auth.uid() and public.is_full_user()
   order by f.created_at, p.user_id;
$$;

create or replace function public.my_requests()
returns table (user_id uuid, username text, name text, public_key text, incoming boolean)
language sql stable security definer set search_path = public as $$
  select p.user_id, p.username, p.nickname, p.public_key, r.to_id = auth.uid()
    from public.friend_requests r
    join public.profiles p on p.user_id = case when r.to_id = auth.uid() then r.from_id else r.to_id end
   where auth.uid() in (r.from_id, r.to_id) and public.is_full_user()
   order by r.created_at;
$$;

-- ---------------------------------------------------------------- RPCs: groups (max 25 members)
create or replace function public.my_groups()
returns jsonb language sql stable security definer set search_path = public as $$
  select coalesce(jsonb_agg(jsonb_build_object(
           'id', g.id, 'name', g.name, 'admin_id', g.admin_id,
           'members', (select coalesce(jsonb_agg(jsonb_build_object(
                           'user_id', p.user_id, 'username', p.username, 'name', p.nickname, 'public_key', p.public_key)
                           order by x.joined_at, x.user_id), '[]'::jsonb)
                         from public.group_members x join public.profiles p on p.user_id = x.user_id
                        where x.group_id = g.id))
           order by g.created_at), '[]'::jsonb)
    from public.groups g
    join public.group_members mine on mine.group_id = g.id and mine.user_id = auth.uid()
   where public.is_full_user();
$$;

-- Admin only; also locks the group row so concurrent member changes queue up.
create or replace function public.require_admin(p_group uuid)
returns uuid language plpgsql security definer set search_path = public as $$
declare me uuid := public.require_full_user();
begin
  perform 1 from public.groups where id = p_group and admin_id = me for update;
  if not found then raise exception 'not_allowed' using errcode = '42501'; end if;
  return me;
end $$;

-- New members must be friends of the caller.
create or replace function public.insert_members(p_group uuid, p_members uuid[])
returns void language plpgsql security definer set search_path = public as $$
begin
  if exists (select 1 from unnest(p_members) m
              where m <> auth.uid()
                and not exists (select 1 from public.friendships f where f.user_id = auth.uid() and f.friend_id = m)) then
    raise exception 'not_friend';
  end if;
  insert into public.group_members (group_id, user_id)
    select p_group, m from unnest(p_members) m on conflict do nothing;
  if (select count(*) from public.group_members where group_id = p_group) > 25 then
    raise exception 'group_full';
  end if;
end $$;

create or replace function public.create_group(p_name text, p_members uuid[])
returns uuid language plpgsql security definer set search_path = public as $$
declare me uuid := public.require_full_user();
        g uuid;
begin
  if (select count(*) from public.group_members where user_id = me) >= 50 then raise exception 'group_limit'; end if;
  insert into public.groups (name, admin_id) values (btrim(p_name), me) returning id into g;
  insert into public.group_members (group_id, user_id) values (g, me);
  perform public.insert_members(g, p_members);
  return g;
end $$;

create or replace function public.add_group_members(p_group uuid, p_members uuid[])
returns void language plpgsql security definer set search_path = public as $$
begin
  perform public.require_admin(p_group);
  perform public.insert_members(p_group, p_members);
end $$;

create or replace function public.remove_group_member(p_group uuid, p_user uuid)
returns void language plpgsql security definer set search_path = public as $$
declare me uuid := public.require_admin(p_group);
begin
  if p_user = me then raise exception 'not_allowed'; end if; -- the admin uses leave_group
  delete from public.group_members where group_id = p_group and user_id = p_user;
end $$;

create or replace function public.leave_group(p_group uuid)
returns void language plpgsql security definer set search_path = public as $$
declare me uuid := public.require_full_user();
begin
  perform 1 from public.groups where id = p_group for update;
  delete from public.group_members where group_id = p_group and user_id = me;
end $$;

create or replace function public.rename_group(p_group uuid, p_name text)
returns void language plpgsql security definer set search_path = public as $$
begin
  perform public.require_admin(p_group);
  update public.groups set name = btrim(p_name) where id = p_group;
end $$;

create or replace function public.delete_group(p_group uuid)
returns void language plpgsql security definer set search_path = public as $$
begin
  perform public.require_admin(p_group);
  delete from public.groups where id = p_group;
end $$;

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
revoke all on public.friend_requests, public.groups, public.group_members, public.search_log from anon, public, authenticated;
grant select on public.profiles    to authenticated;
grant select on public.friendships to authenticated;
grant select, insert, delete on public.moments           to authenticated;
grant select, insert, delete on public.moment_recipients to authenticated;

-- Every function: nobody, then the ones the app (or a policy) calls.
do $$
declare f text;
begin
  foreach f in array array[
    'is_mutual(uuid, uuid)', 'is_moment_sender(uuid)', 'is_moment_recipient(uuid)', 'moment_recipient_count(uuid)',
    'moment_id_from_path(text)', 'mark_seen(uuid)', 'is_full_user()', 'is_group_member(uuid, uuid)', 'can_receive(uuid, uuid)',
    'my_profile()', 'username_available(text)', 'save_profile(text, text, text, boolean, text)', 'set_public_key(text)',
    'search_user(text)', 'send_request(uuid)', 'accept_request(uuid)', 'cancel_request(uuid)', 'decline_request(uuid)',
    'remove_friend(uuid)', 'my_friends()', 'my_requests()', 'my_groups()', 'create_group(text, uuid[])',
    'add_group_members(uuid, uuid[])', 'remove_group_member(uuid, uuid)', 'leave_group(uuid)', 'rename_group(uuid, text)',
    'delete_group(uuid)']
  loop
    execute format('revoke all on function public.%s from public, anon', f);
    execute format('grant execute on function public.%s to authenticated', f);
  end loop;
  foreach f in array array[
    'enforce_friend_cap()', 'enforce_recipient_cap()', 'after_group_member_removed()', 'require_full_user()',
    'lock_users(uuid, uuid)', 'make_friends(uuid, uuid)', 'require_admin(uuid)', 'insert_members(uuid, uuid[])',
    'dumbbo_cleanup()']
  loop
    execute format('revoke all on function public.%s from public, anon, authenticated', f);
  end loop;
end $$;

-- ---------------------------------------------------------------- policies: profiles
-- Own row only. Other users are read through the RPCs above, which never return phone or email.
drop policy if exists profiles_select on public.profiles;
create policy profiles_select on public.profiles for select to authenticated using (user_id = auth.uid());
drop policy if exists profiles_insert on public.profiles;
drop policy if exists profiles_update on public.profiles;

-- ---------------------------------------------------------------- policies: friendships (written only by RPCs)
drop policy if exists friendships_select on public.friendships;
create policy friendships_select on public.friendships for select to authenticated
  using (user_id = auth.uid() or friend_id = auth.uid());
drop policy if exists friendships_insert on public.friendships;
drop policy if exists friendships_delete on public.friendships;

-- ---------------------------------------------------------------- policies: moments
drop policy if exists moments_select on public.moments;
create policy moments_select on public.moments for select to authenticated
  using (sender = auth.uid() or public.is_moment_recipient(id));
drop policy if exists moments_insert on public.moments;
create policy moments_insert on public.moments for insert to authenticated
  with check (sender = auth.uid()
    and (group_id is null or (public.is_full_user() and public.is_group_member(group_id, auth.uid()))));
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
    public.can_receive(moment_id, recipient)
    and public.moment_recipient_count(moment_id) < 26   -- 25 friends + the sender's own row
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
