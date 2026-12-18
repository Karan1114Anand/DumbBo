# Security

If you find a security problem, please open a private security advisory on this repository (Security tab, "Report a vulnerability") or email Karan1114anand@gmail.com. Please do not file public issues for vulnerabilities.

Notes on the design:

- Moments photos are encrypted on the device before upload (AES-256-GCM, keys wrapped per friend with X25519). The server never sees a key.
- The Supabase key in the app is the public anon key. Access is limited by the row-level rules in `supabase/schema.sql`. Never put a service_role key in the app or the repository.
- Backups are disabled and the app has no Accessibility or device-admin access.
- Release builds are signed with a key kept outside the repository.
