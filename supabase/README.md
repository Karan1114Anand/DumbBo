# DumbBo Moments: Supabase setup

Backend for Moments. The server stores only ciphertext and per-recipient wrapped keys. No secrets live in this repo.

## Owner steps
1. Create a Supabase project (free tier is fine).
2. Dashboard > Authentication > Sign In / Providers: enable **Allow anonymous sign-ins**.
3. Dashboard > SQL Editor > New query > paste all of `supabase/schema.sql` > Run. Safe to re-run later.
4. Then enable Database > Extensions > `pg_cron`, open a new query, paste `supabase/cleanup.sql` > Run (hourly cleanup of expired Moments). If it fails, Moments still work.
4. Dashboard > Project Settings > API: copy the Project URL and the **publishable (anon) key** only. Never use the service_role/secret key.
5. Local build: add to `local.properties` (not committed):
   `SUPABASE_URL=...` and `SUPABASE_ANON_KEY=...`
6. CI: GitHub repo > Settings > Secrets and variables > Actions > New repository secret, add `SUPABASE_URL` and `SUPABASE_ANON_KEY`.

## Notes
- Free tier pauses a project after about a week of inactivity; resume it in the dashboard (data is kept).
- Test users: Dashboard > Authentication > Users (anonymous users are listed there). Delete a user to remove them; run `delete from public.moments where sender = '<uid>';` for leftovers.
- Cleanup: pg_cron job `dumbbo-cleanup` runs hourly and deletes moments (recipient rows cascade) older than 7 days, or older than 24 h with every non-sender recipient having seen it. Ciphertext files of expired moments are removed by the sender's phone (it knows its own ids); once the rows are gone nobody can fetch or decrypt them (wrapped keys are deleted). An Edge Function sweep is out of scope.
- Friend codes carry the public key out of band, so the server cannot swap keys. A user who adds you can read your nickname and public key (both are non-secret by design).
- Moment recipients: max 11 rows per moment (10 friends plus the sender's own row).

## Appendix: access table (role `authenticated` = any signed-in anonymous user; `anon` and unauthenticated: nothing, grants revoked)
| Table / object | SELECT | INSERT | UPDATE | DELETE |
|---|---|---|---|---|
| profiles | self; users with a friendship row to/from that profile | self only | self only | nobody |
| friendships | either side | only as `user_id = self` (max 10 per user, trigger) | nobody | either side |
| moments | sender; recipients | only as sender = self | nobody | sender |
| moment_recipients | the recipient row's user; the moment's sender | moment's sender only, recipient = self or mutual friend, max 11, `seen_at` null | nobody directly; recipient via `mark_seen()` on own row only | moment's sender |
| storage `moments` | folder owner; recipients of that moment | folder owner, path `<uid>/<moment>/(selfie\|rear).bin`, own moment row must exist | nobody | folder owner |
| `mark_seen`, helpers | authenticated only; `dumbbo_cleanup` and the cap trigger: no API role | | | |

Holes checked: cross-user reads need a recipient/sender/friendship row; strangers cannot add recipients (`is_mutual` required, and it only answers for the caller's own pairs); recipients cannot alter anything but `seen_at` (via function); path spoofing (`../`, other folder, extra segments) fails the strict lowercase regex in `moment_id_from_path`; foreign folder write fails `foldername[1] = auth.uid()`; unauthenticated role has no table grants.


## Known limitation
After an unsend or expiry the storage CDN may keep serving the cached *encrypted* blob for up to about an hour. The recipient rows (and so the wrapped keys) are deleted at once, so nobody can decrypt it; it only affects storage hygiene.
