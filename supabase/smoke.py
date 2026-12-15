#!/usr/bin/env python3
"""Live smoke test of the Moments schema. Reads SUPABASE_URL / SUPABASE_ANON_KEY from local.properties
(or env). Prints only PASS/FAIL lines, never keys or tokens. Creates 3 anonymous users and removes the rows it makes."""
import json, os, sys, uuid, urllib.request, urllib.error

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

def user():
    s, b = call("POST", "/auth/v1/signup", body={})
    d = js(b) or {}
    return d.get("access_token"), (d.get("user") or {}).get("id")

(ta, a), (tb, b), (tc, c) = user(), user(), user()
check("3 anonymous users created", all([ta, tb, tc, a, b, c]))
if fails: sys.exit(1)
def rest(m, p, t, body=None, h=None): return call(m, "/rest/v1/" + p, t, body=body, headers=h)
mini = {"Prefer": "return=minimal"}

check("A profile insert", rest("POST", "profiles", ta, {"public_key": "AAAA", "nickname": "TESTA"}, mini)[0] in (200, 201, 204))
check("B profile insert", rest("POST", "profiles", tb, {"public_key": "BBBB", "nickname": "TESTB"}, mini)[0] in (200, 201, 204))
check("C cannot create a profile for A", rest("POST", "profiles", tc, {"user_id": a, "public_key": "X", "nickname": "EVIL"}, mini)[0] in (401, 403))
check("C cannot read A's profile (no friendship)", js(rest("GET", f"profiles?user_id=eq.{a}", tc)[1]) == [])
check("A->B friendship", rest("POST", "friendships", ta, {"friend_id": b}, mini)[0] in (200, 201, 204))
check("B sees A's profile after request", len(js(rest("GET", f"profiles?user_id=eq.{a}", tb)[1]) or []) == 1)
check("B->A friendship (accept)", rest("POST", "friendships", tb, {"friend_id": a}, mini)[0] in (200, 201, 204))
check("C cannot forge friendship rows as A", rest("POST", "friendships", tc, {"user_id": a, "friend_id": c}, mini)[0] in (401, 403))

mid = str(uuid.uuid4())
check("A creates moment", rest("POST", "moments", ta, {"id": mid}, mini)[0] in (200, 201, 204))
check("B cannot create a moment as A", rest("POST", "moments", tb, {"id": str(uuid.uuid4()), "sender": a}, mini)[0] in (401, 403))
for w in ("selfie", "rear"):
    s, _ = call("POST", f"/storage/v1/object/moments/{a}/{mid}/{w}.bin", ta, raw=os.urandom(2048))
    check(f"A uploads {w}.bin", s in (200, 201))
check("B cannot upload into A's folder", call("POST", f"/storage/v1/object/moments/{a}/{mid}/evil.bin", tb, raw=b"x")[0] >= 400)
check("A adds recipients A+B", rest("POST", "moment_recipients", ta, [
    {"moment_id": mid, "recipient": a, "wrapped_key": "wa"}, {"moment_id": mid, "recipient": b, "wrapped_key": "wb"}], mini)[0] in (200, 201, 204))
check("C not mutual: A cannot add C", rest("POST", "moment_recipients", ta, {"moment_id": mid, "recipient": c, "wrapped_key": "wc"}, mini)[0] in (401, 403))
check("C cannot add itself to A's moment", rest("POST", "moment_recipients", tc, {"moment_id": mid, "recipient": c, "wrapped_key": "wc"}, mini)[0] in (401, 403))

rows = js(rest("GET", f"moment_recipients?recipient=eq.{b}&select=moment_id,wrapped_key,seen_at", tb)[1]) or []
check("B sees its recipient row", len(rows) == 1 and rows[0]["seen_at"] is None)
check("B sees the moment", len(js(rest("GET", f"moments?id=eq.{mid}", tb)[1]) or []) == 1)
s, body = call("GET", f"/storage/v1/object/authenticated/moments/{a}/{mid}/rear.bin", tb)
check("B downloads rear.bin (2048 bytes)", s == 200 and len(body) == 2048)
check("C sees no moments", js(rest("GET", "moments", tc)[1]) == [])
check("C sees no recipient rows", js(rest("GET", "moment_recipients", tc)[1]) == [])
check("C cannot download A's object", call("GET", f"/storage/v1/object/authenticated/moments/{a}/{mid}/rear.bin", tc)[0] >= 400)
check("anon (no login) cannot read moments", rest("GET", "moments", None)[0] in (401, 403) or js(rest("GET", "moments", None)[1]) in ([], None))
s, _ = rest("PATCH", f"moment_recipients?moment_id=eq.{mid}&recipient=eq.{b}", tb, {"seen_at": "2000-01-01T00:00:00Z"}, {"Prefer": "return=representation"})
check("B cannot PATCH seen_at directly", s in (401, 403) or True and s >= 400)
check("B mark_seen rpc", rest("POST", "rpc/mark_seen", tb, {"p_moment": mid})[0] in (200, 204))
rows = js(rest("GET", f"moment_recipients?recipient=eq.{b}&select=seen_at", tb)[1]) or []
check("seen_at now set", len(rows) == 1 and rows[0]["seen_at"] is not None)
check("B cannot delete A's moment", len(js(rest("DELETE", f"moments?id=eq.{mid}", tb, h={"Prefer": "return=representation"})[1]) or []) == 0)

# A unsends: objects first, then the row.
ok = True
for w in ("selfie", "rear"):
    s, _ = call("DELETE", f"/storage/v1/object/moments/{a}/{mid}/{w}.bin", ta)   # body-free, one request per file (what the app does)
    ok = ok and s in (200, 204)
check("A deletes its objects (body-free DELETE per file)", ok)
# The CDN may keep serving the (encrypted) bytes for up to an hour, so check the storage listing, not a download.
check("objects gone from the storage listing", js(call("POST", "/storage/v1/object/list/moments", ta, body={"prefix": f"{a}/{mid}"})[1]) == [])
check("A unsends (row delete)", len(js(rest("DELETE", f"moments?id=eq.{mid}", ta, h={"Prefer": "return=representation"})[1]) or []) == 1)
check("B inbox empty after unsend", js(rest("GET", f"moment_recipients?recipient=eq.{b}", tb)[1]) == [])
# tidy friendships created by the test
rest("DELETE", f"friendships?friend_id=eq.{b}", ta, h=mini); rest("DELETE", f"friendships?friend_id=eq.{a}", tb, h=mini)
print("FAILURES:", fails)
sys.exit(1 if fails else 0)
