#!/usr/bin/env python3
"""Live smoke test of the Moments schema. Run from the repo root: python3 supabase/smoke.py

Reads SUPABASE_URL / SUPABASE_ANON_KEY from local.properties (or env). Sign-up needs an emailed code, so it signs in
to THREE THROWAWAY ACCOUNTS you create first (Dashboard > Authentication > Users > Add user > auto confirm):
  smoke1@example.com, smoke2@example.com, smoke3@example.com, all with one password
then run it and type the password when asked (SMOKE_EMAILS and SMOKE_PASSWORD override).
It overwrites their profiles and removes their friendships with each other, so never use real accounts.
Prints only PASS/FAIL lines, never keys, tokens or passwords."""
import getpass, json, os, sys, uuid, urllib.request, urllib.error

def cfg():
    v = {k: os.environ.get(k) for k in ("SUPABASE_URL", "SUPABASE_ANON_KEY")}
    if not all(v.values()):
        for line in open("local.properties"):
            if "=" in line:
                k, _, val = line.strip().partition("=")
                if k in v and not v[k]: v[k] = val
    return v["SUPABASE_URL"].rstrip("/"), v["SUPABASE_ANON_KEY"]
URL, KEY = cfg()

def call(method, path, token=None, body=None, raw=None, headers=None):
    h = {"apikey": KEY}
    if token: h["Authorization"] = "Bearer " + token
    data = None
    if raw is not None: data = raw; h["Content-Type"] = "application/octet-stream"
    elif body is not None: data = json.dumps(body).encode(); h["Content-Type"] = "application/json"
    h.update(headers or {})
    req = urllib.request.Request(URL + path, data=data, method=method, headers=h)
    try:
        with urllib.request.urlopen(req, timeout=30) as r: return r.status, r.read()
    except urllib.error.HTTPError as e: return e.code, e.read()

def js(b):
    try: return json.loads(b)
    except Exception: return None

fails = 0
def check(name, ok):
    global fails
    print(("PASS " if ok else "FAIL ") + name)
    if not ok: fails += 1

def signin(email, password):
    s, b = call("POST", "/auth/v1/token?grant_type=password", body={"email": email, "password": password})
    d = js(b) or {}
    if s != 200:
        sys.exit("cannot sign in a test account (HTTP %d)" % s)
    return d["access_token"], d["user"]["id"]

def rest(method, path, token, body=None, h=None):
    return call(method, "/rest/v1/" + path, token, body, headers=h)

def rpc(name, token, **args):
    s, b = rest("POST", "rpc/" + name, token, args)
    return s, js(b)

emails = [e.strip() for e in os.environ.get("SMOKE_EMAILS", "smoke1@example.com,smoke2@example.com,smoke3@example.com").split(",") if e.strip()]
password = os.environ.get("SMOKE_PASSWORD") or (getpass.getpass("Test account password: ") if sys.stdin.isatty() else None)
if len(emails) != 3 or not password:
    sys.exit(__doc__)
(ta, a), (tb, b), (tc, c) = [signin(e, password) for e in emails]
tokens, ids = (ta, tb, tc), (a, b, c)
names = ["smoke_" + u.replace("-", "")[:10] for u in ids]
mini = {"Prefer": "return=minimal"}

def cleanup_friends():
    for t, me in zip(tokens, ids):
        for other in ids:
            if other != me:
                rpc("remove_friend", t, p_user=other)

cleanup_friends()
for t, n in zip(tokens, names):
    check("save profile", rpc("save_profile", t, p_username=n, p_name="Smoke", p_phone=None, p_searchable=True, p_public_key="PK")[0] in (200, 204))
check("taken username is refused", rpc("save_profile", tb, p_username=names[0], p_name="x", p_phone=None, p_searchable=True, p_public_key="PK")[0] == 409)
s, found = rpc("search_user", ta, p_query=names[1])
check("search by username finds B without phone or email", s == 200 and [r["user_id"] for r in found] == [b] and set(found[0]) == {"user_id", "username", "name", "public_key"})
s, found = rpc("search_user", ta, p_query=names[1][:-1])
check("partial username finds nothing", s == 200 and found == [])
check("only own profile is readable", [r["user_id"] for r in js(rest("GET", "profiles?select=user_id", ta)[1]) or []] == [a])
check("friendships cannot be written directly", rest("POST", "friendships", ta, {"user_id": a, "friend_id": b}, mini)[0] in (401, 403))

check("A requests B", rpc("send_request", ta, p_user=b) == (200, "sent"))
check("B accepts", rpc("accept_request", tb, p_user=a)[0] in (200, 204))
check("C requests A", rpc("send_request", tc, p_user=a) == (200, "sent"))
check("A asking C back accepts", rpc("send_request", ta, p_user=c) == (200, "accepted"))

s, gid = rpc("create_group", ta, p_name="Smoke", p_members=[b, c])
check("A creates a group with B and C", s == 200 and isinstance(gid, str))
mid = str(uuid.uuid4())
check("B posts to the group", rest("POST", "moments", tb, {"id": mid, "group_id": gid}, mini)[0] == 201)
check("B uploads", call("POST", f"/storage/v1/object/moments/{b}/{mid}/rear.bin", tb, raw=os.urandom(2048))[0] in (200, 201))
rows = [{"moment_id": mid, "recipient": u, "wrapped_key": "w"} for u in ids]
check("B addresses every member, friend or not", rest("POST", "moment_recipients", tb, rows, mini)[0] in (200, 201, 204))
s, body = call("GET", f"/storage/v1/object/authenticated/moments/{b}/{mid}/rear.bin", tc)
check("C downloads it", s == 200 and len(body) == 2048)
check("C marks it seen", rpc("mark_seen", tc, p_moment=mid)[0] in (200, 204))
check("C cannot delete B's moment", js(rest("DELETE", f"moments?id=eq.{mid}", tc, h={"Prefer": "return=representation"})[1]) == [])
check("B deletes its object", call("DELETE", f"/storage/v1/object/moments/{b}/{mid}/rear.bin", tb)[0] in (200, 204))
check("B unsends", len(js(rest("DELETE", f"moments?id=eq.{mid}", tb, h={"Prefer": "return=representation"})[1]) or []) == 1)

check("A removes C from the group", rpc("remove_group_member", ta, p_group=gid, p_user=c)[0] in (200, 204))
check("C can no longer post to it", rest("POST", "moments", tc, {"id": str(uuid.uuid4()), "group_id": gid}, mini)[0] in (401, 403))
check("A deletes the group", rpc("delete_group", ta, p_group=gid)[0] in (200, 204))

check("usage table is not readable", rest("GET", "usage_days", ta)[0] in (401, 403))
check("bad usage report is refused", call("POST", "/rest/v1/rpc/report_usage", body={
    "p_install_id": str(uuid.uuid4()), "p_day": "2000-01-01", "p_app_version": "smoke", "p_sent": 0, "p_received": 0})[0] == 400)
cleanup_friends()
print("FAILURES:", fails)
sys.exit(1 if fails else 0)
