# DumbBo Moments: Supabase setup

Backend for Moments. Photos reach the server only as ciphertext with per-recipient wrapped keys. No secrets live in this repo.

## Owner steps

### 1. Project and database
1. Create a Supabase project (the free tier is fine).
2. SQL Editor > New query: paste all of `schema.sql` > Run. Safe to re-run, including over the older friend-code schema.
3. Do the same with `usage.sql` (install and daily-use counts).
4. Database > Extensions > enable `pg_cron`, then run `cleanup.sql` (hourly removal of expired Moments). Moments work without it.

Once the new `schema.sql` has run, older app versions can no longer add friends. Old one-sided adds become pending requests.

### 2. Email sign-up
1. Authentication > Sign In / Providers > Email: enabled, **Confirm email** on, minimum password length 8, email OTP length 6.
2. Authentication > Emails > SMTP settings: add your own SMTP server (a Gmail app password works). The built-in mailer sends only a few emails an hour.
3. Authentication > Emails > Templates: the app asks for a code, not a link, so put `{{ .Token }}` in **Confirm signup**, **Reset password** and **Change email address**.

Anonymous sign-ins are no longer needed by new versions. Leave them enabled until old installs have updated, so their existing accounts can be upgraded.

### 3. Google sign-in (optional; without it the button is hidden)
1. Google Cloud console > APIs & Services: configure the consent screen, then create a **Web** OAuth client id.
2. Create an **Android** client id for package `com.dumbbo.launcher` with the SHA-1 of the signing key (the release key CI uses; add a second one for your local debug key).
3. Supabase > Authentication > Providers > Google: enable, enter the web client id and secret. Also enable **Allow manual linking** so old anonymous users keep their id.
4. Set `GOOGLE_WEB_CLIENT_ID` (the web one) as below.

### 4. App configuration
Project Settings > API: copy the Project URL and the **publishable (anon) key** only, never the service_role key.
Put `SUPABASE_URL`, `SUPABASE_ANON_KEY` and `GOOGLE_WEB_CLIENT_ID` in `local.properties` (not committed), and add the same
names as GitHub repository secrets for CI.

### 5. Check it
`python3 supabase/smoke.py` (needs three throwaway accounts; see the top of the file).

## Usage numbers
SQL Editor: `select * from public.usage_stats order by day desc limit 30;`
Columns are explained at the top of `usage.sql`. The app cannot read them. Uninstalls are not seen, and because the app's
key is public, someone determined could send fake counts.

## Who can do what
- Signed-out and anonymous users get none of the profile, friend or group functions.
- A user reads only their own profile row. Others are visible through functions that return id, username, name and public key, never email or phone.
- Search is an exact match on username, email or phone, skips users who turned search off, and is rate limited.
- Friendships and groups are written only by database functions. Friends are always mutual, at most 25.
- Groups have one admin and at most 25 members; only the admin adds (from their own friends), removes, renames or deletes.
- A Moment can go to friends, or to members of a group the sender belongs to. Only its recipients can download it.
- Public keys come from the server, so whoever controls the server could substitute them. Encryption protects photos from reading stored data, not from a malicious server operator.

## Notes
- The free tier pauses a project after about a week of inactivity; resume it in the dashboard.
- Phone numbers are not verified, and are matched exactly as saved (include the country code both times).
- After an unsend or expiry the storage CDN may keep serving the cached *encrypted* file for up to about an hour.
