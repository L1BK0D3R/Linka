#!/usr/bin/env python3
"""Send an instant update push after a release is published.

Reads the Firebase service-account JSON from the
FIREBASE_SERVICE_ACCOUNT_JSON Actions secret (never committed)
and sends a data-only FCM message to the linka_updates topic.
The app reacts by running its normal update check and posting
the Download notification, so no APK details travel in the push.
Skips quietly when the secret is not configured.
"""
import base64, json, os, subprocess, sys, tempfile, time
import urllib.parse, urllib.request, urllib.error

raw = os.environ.get("FIREBASE_SERVICE_ACCOUNT_JSON", "").strip()
if not raw:
    print("FIREBASE_SERVICE_ACCOUNT_JSON not set; skipping FCM push.")
    sys.exit(0)
sa = json.loads(raw)
project = sa["project_id"]
run = os.environ.get("GITHUB_RUN_NUMBER", "")


def b64u(b):
    return base64.urlsafe_b64encode(b).rstrip(b"=").decode()


now = int(time.time())
signing = (
    b64u(json.dumps({"alg": "RS256", "typ": "JWT"}).encode())
    + "."
    + b64u(json.dumps({
        "iss": sa["client_email"], "sub": sa["client_email"],
        "aud": sa["token_uri"], "iat": now, "exp": now + 3600,
        "scope": "https://www.googleapis.com/auth/firebase.messaging",
    }).encode())
)
fd, keypath = tempfile.mkstemp()
try:
    os.fchmod(fd, 0o600)
    os.write(fd, sa["private_key"].encode())
    os.close(fd)
    sig = subprocess.run(
        ["openssl", "dgst", "-sha256", "-sign", keypath],
        input=signing.encode(), capture_output=True, check=True).stdout
finally:
    os.unlink(keypath)
jwt = signing + "." + b64u(sig)

body = urllib.parse.urlencode({
    "grant_type": "urn:ietf:params:oauth:grant-type:jwt-bearer",
    "assertion": jwt,
}).encode()
req = urllib.request.Request(
    sa["token_uri"], data=body,
    headers={"Content-Type": "application/x-www-form-urlencoded"})
token = json.load(urllib.request.urlopen(req, timeout=30))["access_token"]

message = {"message": {
    "topic": "linka_updates",
    "data": {"type": "update", "tag": f"v1.1.{run}",
             "version_code": str(int(run) + 100) if run.isdigit() else ""},
    "android": {"priority": "HIGH", "ttl": "86400s"},
}}
req = urllib.request.Request(
    f"https://fcm.googleapis.com/v1/projects/{project}/messages:send",
    data=json.dumps(message).encode(), method="POST",
    headers={"Authorization": "Bearer " + token,
             "Content-Type": "application/json"})
try:
    with urllib.request.urlopen(req, timeout=30) as resp:
        print("FCM push sent:", resp.status, resp.read().decode()[:200])
except urllib.error.HTTPError as e:
    # A failed push must not fail the release: the hourly
    # background check in the app is the fallback.
    print("FCM push failed (release still published):",
          e.code, e.read().decode()[:300])
