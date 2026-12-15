# M7 Moments — design (supersedes the Moments lines in the main spec §8/§9)

Status: awaiting owner approval. Items marked **[my call]** were decided by the assistant, not the owner.

## 1. Intent
A quiet BeReal-style "here's what I'm doing right now" shared with a few close friends: one Moment = one selfie + one rear-camera photo. No feed, likes or comments. Friends only look. Calm, optional, never nagging.

## 2. Goals / non-goals / anti-goals
Goals: private (server cannot read photos), small friend circle, fast to post, unsend at any time, works inside the black-and-white launcher.
Non-goals: replies/reactions, public discovery, videos, backups, web access, iOS.
Anti-goals: any photo readable by the server or by non-friends; location leaking in photos; a daily notification the owner cannot switch off; Moments UI appearing in Normal mode.

## 3. Owner's rules (decided)
1. A Moment is 2 photos (selfie first, then rear), taken in one flow, sent to the friends chosen at send time.
2. **Photos are end-to-end encrypted (approach B).** The server only holds ciphertext.
3. Trigger: **C** — post any time from the Moments page, plus an optional daily random nudge (waking hours only; setting can turn it off).
4. Lifetime: a Moment lasts **24 h**. A newer Moment from the same sender replaces it for friends who already saw it. A friend who has **not opened** the old one still gets it (old first, then the new one). Unseen Moments are deleted after **7 days** at most [owner agreed].
5. **Audience at send time:** three choices — **ALL FRIENDS**, **CLOSE FRIENDS**, **CUSTOM**. Each friend has a `close` flag (toggle in the friends screen). CUSTOM = one saved, editable custom list that can also be adjusted by ticking friends at send time **[my call: one saved list, not several named lists]**. The audience is resolved on the phone into the recipient list, so the server never learns list names or which list was used.
6. **Standalone mode:** DumbBo can be used **only for Moments**, without being the launcher. In that mode Moments is reached through an app icon and a **home-screen widget**; none of the launcher features run (§7b).
7. **Unsend**: the sender can delete a Moment from one friend or from all friends at any time (accidental send). It disappears from their phones and the server.

## 4. Approaches considered
A. Supabase, plain private bucket + RLS + signed URLs (server could read photos). Rejected by owner.
**B. Supabase, client-side encryption (chosen).** More work (key exchange, crypto) but the server only sees ciphertext and metadata.
C. Peer-to-peer. Not feasible without a server on phones behind NAT.

## 5. Architecture
- **Identity [my call]:** on first use the app generates an X25519 key pair (Tink HPKE) stored app-private, wrapped by an Android Keystore AES key; not backed up (allowBackup=false). Lost/reinstalled phone = new identity; friends re-add. Supabase **anonymous auth** gives each install a user id (no email/phone).
- **Friend code [my call]:** a text code = base32(user id + public key + nickname). Exchanged out-of-band (message, in person), so the server cannot swap keys. Adding is two-way: A enters B's code, B enters A's code (or accepts the request that appears). Cap **10 friends**. Nicknames are set locally. Remove friend supported.
- **Moment crypto:** per Moment a random AES-256-GCM key encrypts each JPEG; that key is HPKE-wrapped separately to each chosen friend's public key (and to the sender, so the sender sees their own). Server stores ciphertext + per-recipient wrapped key.
- **Server (Supabase):** tables `friendships`, `moments(id, sender, created_at, deleted)`, `recipients(moment_id, recipient, wrapped_key, seen_at)`; private storage bucket `moments` (`<moment_id>/selfie.bin`, `rear.bin`). Row-level security: a user reads only rows/objects where they are sender or recipient; only sender inserts/deletes; recipient may set own `seen_at`. A scheduled job (pg_cron) deletes rows+objects that no recipient can still see (visibility rule §6) and everything older than 7 days. Setup is a checked-in SQL file `supabase/schema.sql` (no secrets) the owner runs once in the Supabase dashboard.
- **Client networking [my call]:** small dependency set: CameraX, Tink, OkHttp + kotlinx.serialization against Supabase REST/Storage (no supabase-kt). New permissions: `INTERNET`, `CAMERA` (guided, requested only when opening the camera). Keys `SUPABASE_URL`/`SUPABASE_ANON_KEY` come from `local.properties`/CI secrets into BuildConfig, **never committed**. The CI release workflow needs the two secrets added by the owner.
- **Delivery [my call]:** no Firebase/Google push. Check for new Moments on app resume and with a WorkManager periodic job (~15 min, waking hours, not in Sleep); quiet notification "<nickname> posted". Receive-only in Sleep, silent.
- **Photo handling [my call]:** downscale to max 1280 px, JPEG ~q80 (~200–300 KB), **strip all EXIF/location**, encrypt, upload. Decrypted copies only in memory/app cache, cleared when a Moment expires. Sender keeps their own latest Moment locally.
- **Daily nudge [my call]:** reuses M6 alarm patterns; one random time per day inside waking hours; inexact alarm; setting `Moments nudge` on/off (default on); nothing in Sleep or Normal mode.

## 6. Visibility rule (pure function, TDD)
For a recipient at time `now` and a sender's Moments (not deleted): a Moment is **visible** if
- unseen and age < 7 days, or
- seen and age < 24 h and no newer Moment from that sender exists that this recipient has already received.
Display order: oldest unseen first, then the latest. Once seen and superseded or older than 24 h it is removed locally and from the server when no recipient can see it.

## 7. UI (black and white, mono, outlines, ≥48dp targets)
- Pager becomes 3 pages: Home, Walkman, **Moments** (page order to be checked against the other session's Home redesign) [my call].
- Moments page: header, row of friend tiles (nickname + dot when new), `POST` button, small `SENT TO` strip showing your last Moment with `UNSEND`.
- Camera flow: selfie → rear (CameraX, ~1 s apart, preview, retake), choose audience (`ALL` / `CLOSE` / `CUSTOM` pills, default = last used; CUSTOM shows friend checkboxes), SEND with a confirm line naming the audience and count.
- Viewer: rear photo large with selfie as a small outlined inset (tap to swap), uncropped; shows time ago.
- Friends screen: MY CODE (copy), ADD FRIEND (paste code), pending requests, remove, per-friend `CLOSE` toggle, `CUSTOM LIST` editor.
- Normal mode: no DumbBo UI. Onboarding step "Moments: needs internet and camera. Your photos are encrypted so only your friends can open them" (optional, skippable).

### 7a. Launcher-mode entry on Home (owner decision, supersedes the 3-box idea)
- The dock's UPI slot (next to Phone, WhatsApp, Camera) shows the **UPI app the owner selected in settings** (the one currently on the left rail).
- The rail slot freed by that app becomes the **Moments icon**: a black-and-white `M` with a tiny Pikachu image (the owner's cutout) next to it, with a `NEW` dot when there are unseen Moments. Tapping it scrolls to the Moments page (page 3).
- No extra boxes on Home and no overlay. The polaroid look applies to the Moments page (viewer, selfie inset) and to the widget.

## 7b. Standalone "Moments only" mode (no launcher) **[my calls throughout]**
- Choice at onboarding and in settings: **USE AS LAUNCHER** (everything) or **MOMENTS ONLY**. Switchable later; switching never deletes friends or keys.
- Moments only: no Home-role request, no Simple/Normal/Sleep modes, no notification access, no mood/water/habit/walkman/steps features, no app-list screens. Only: onboarding (name, code, permissions camera + notifications), Moments screens (§7), settings (nudge, widget options, mode switch).
- Needs a normal **app icon** (a `LAUNCHER` activity for Moments; the launcher `HOME` entry stays but is only used in launcher mode). In Moments-only mode the Home role is never requested and DumbBo never forwards or intercepts Home.
- **Widget** (also available in launcher mode): one resizable home-screen widget with a polaroid look (App Widget, `RemoteViews`, no extra permission) showing the **latest unseen friend's Moment** (rear photo with selfie inset, nickname, time ago), a `POST` button and a `NEW` marker; tap opens the viewer / camera flow in the app. Widgets cannot take photos or decrypt keys inline, so the camera and viewer stay in the app. Photos are decrypted by the app and put on the widget as small bitmaps (~400 px); the decrypted cache is app-private and cleared on expiry or unsend. Setting **`SHOW PHOTO ON WIDGET`** (default on); when off the widget shows only nickname + `NEW`, so a glance at the home screen doesn't expose a photo. Widget refresh: after each poll, on seen/unsend, and at expiry.
- Polling/notifications (§5) work in this mode too; the optional daily nudge is the only reminder.

## 8. Failure modes to design for
No network on post (queue and retry, show state); friend removed mid-send; wrap for a friend whose key is invalid; key lost (cannot decrypt → show "cannot open", never crash); clock skew (use server time for ages); duplicate retries (idempotent upload by moment id); sender unsend racing a download; 10-friend cap; rate limit/size caps server-side; account recreated.

## 9. Milestone split (each task test-first, one review per sub-milestone, APK after each)
- **M7a pure core + crypto:** visibility rule, friend-code codec, crypto (Tink) round trips, image prep (size/EXIF strip), fake backend interface. No network.
- **M7b backend client + schema:** `supabase/schema.sql`, repository (auth, friends, post, fetch, seen, unsend), WorkManager polling, notification. Needs the owner's Supabase URL + anon key to verify against the real server (asked when this phase starts).
- **M7c UI:** pager page, friends (close flag, custom list), audience picker, camera flow, viewer, unsend, nudge, settings, onboarding step.
- **M7d Moments-only mode + widget:** mode choice (onboarding/settings), LAUNCHER activity, slimmed navigation, App Widget (provider, bitmap cache, refresh hooks, `SHOW PHOTO ON WIDGET`).

## 10. Left to the builder
Exact HPKE suite parameters, DB column types/indexes, polling constants, button copy, layout details inside the rules above.
