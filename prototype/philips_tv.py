"""Minimal Philips JointSPACE (API v6) client: pairing + digest-auth requests.

Uses only the Python standard library so it runs on any stock macOS/Python 3.
Pairing scheme follows the public Pylips project (github.com/eslavnov/pylips).
"""
import base64
import hashlib
import hmac
import http.client
import json
import os
import random
import ssl
import string
import sys
import time

# Shared secret used by Philips Android TVs for the pairing signature (public, from Pylips).
SECRET_KEY = base64.b64decode(
    "ZmVay1EQVFOaZhwQ4Kv81ypLAZNczV9sG4KkseXWn1NEk6cXmPKO/MCa9sryslvLCFMnNe4Z4CPXzToowvhHvA=="
)

HERE = os.path.dirname(os.path.abspath(__file__))
CRED_FILE = os.path.join(HERE, "tv_credentials.json")
PENDING_FILE = os.path.join(HERE, ".pair_pending.json")

_ctx = ssl.create_default_context()
_ctx.check_hostname = False
_ctx.verify_mode = ssl.CERT_NONE  # TV uses a self-signed certificate


class TV:
    def __init__(self, host, user=None, password=None, port=1926, secure=True):
        self.host, self.port, self.secure = host, port, secure
        self.user, self.password = user, password
        self.conn = None
        self._digest = None  # (realm, nonce, qop, opaque)
        self._nc = 0

    def _connect(self):
        if self.conn is None:
            if self.secure:
                self.conn = http.client.HTTPSConnection(self.host, self.port, context=_ctx, timeout=5)
            else:
                self.conn = http.client.HTTPConnection(self.host, self.port, timeout=5)
        return self.conn

    def _auth_header(self, method, path):
        realm, nonce, qop, opaque = self._digest
        ha1 = hashlib.md5(f"{self.user}:{realm}:{self.password}".encode()).hexdigest()
        ha2 = hashlib.md5(f"{method}:{path}".encode()).hexdigest()
        self._nc += 1
        nc = f"{self._nc:08x}"
        cnonce = "".join(random.choices(string.hexdigits.lower(), k=16))
        if qop:
            resp = hashlib.md5(f"{ha1}:{nonce}:{nc}:{cnonce}:auth:{ha2}".encode()).hexdigest()
        else:
            resp = hashlib.md5(f"{ha1}:{nonce}:{ha2}".encode()).hexdigest()
        h = f'Digest username="{self.user}", realm="{realm}", nonce="{nonce}", uri="{path}", response="{resp}", algorithm=MD5'
        if qop:
            h += f', qop=auth, nc={nc}, cnonce="{cnonce}"'
        if opaque:
            h += f', opaque="{opaque}"'
        return h

    @staticmethod
    def _parse_challenge(value):
        value = value.split(" ", 1)[1]
        parts = {}
        for item in value.split(","):
            if "=" in item:
                k, v = item.strip().split("=", 1)
                parts[k.strip()] = v.strip().strip('"')
        return parts.get("realm"), parts.get("nonce"), parts.get("qop"), parts.get("opaque")

    def request(self, method, path, body=None, _retry=True):
        path = "/6/" + path.lstrip("/")
        data = json.dumps(body).encode() if body is not None else None
        headers = {"Content-Type": "application/json"} if data else {}
        if self.user and self._digest:
            headers["Authorization"] = self._auth_header(method, path)
        try:
            c = self._connect()
            c.request(method, path, body=data, headers=headers)
            r = c.getresponse()
            raw = r.read()
        except (http.client.HTTPException, OSError):
            self.conn = None
            if _retry:
                return self.request(method, path[3:], body, _retry=False)
            raise
        if r.status == 401 and self.user and _retry:
            chal = r.getheader("WWW-Authenticate")
            if chal and chal.lower().startswith("digest"):
                self._digest = self._parse_challenge(chal)
                self._nc = 0
                return self.request(method, path[3:], body, _retry=False)
        text = raw.decode(errors="replace")
        try:
            return r.status, json.loads(text) if text.strip() else None
        except json.JSONDecodeError:
            return r.status, text

    def get(self, path):
        return self.request("GET", path)

    def post(self, path, body):
        return self.request("POST", path, body)


def _device(device_id):
    return {
        "device_name": "AmbiHueBridge",
        "device_os": "Android",
        "app_name": "AmbiHueBridge",
        "type": "native",
        "app_id": "app.id",
        "id": device_id,
    }


def pair_request(host):
    device_id = "".join(random.choices(string.ascii_letters + string.digits, k=16))
    tv = TV(host)
    status, resp = tv.post("pair/request", {"scope": ["read", "write", "control"], "device": _device(device_id)})
    if status != 200 or not isinstance(resp, dict) or "auth_key" not in resp:
        print("pair/request failed:", status, resp)
        sys.exit(1)
    with open(PENDING_FILE, "w") as f:
        json.dump({"host": host, "device_id": device_id, "auth_key": resp["auth_key"],
                   "timestamp": resp["timestamp"]}, f)
    os.chmod(PENDING_FILE, 0o600)
    print("Pairing requested. TV shows a PIN now. timeout:", resp.get("timeout"))


def pair_grant(pin):
    with open(PENDING_FILE) as f:
        p = json.load(f)
    ts = p["timestamp"]
    sig = hmac.new(SECRET_KEY, (str(ts) + str(pin)).encode(), hashlib.sha1).hexdigest()
    auth = {"auth_AppId": "1", "pin": str(pin), "auth_timestamp": ts,
            "auth_signature": base64.b64encode(sig.encode()).decode()}
    tv = TV(p["host"], p["device_id"], p["auth_key"])
    status, resp = tv.post("pair/grant", {"auth": auth, "device": _device(p["device_id"])})
    print("pair/grant:", status, resp)
    if status == 200:
        with open(CRED_FILE, "w") as f:
            json.dump({"host": p["host"], "user": p["device_id"], "password": p["auth_key"]}, f)
        os.chmod(CRED_FILE, 0o600)
        os.remove(PENDING_FILE)
        print("Saved credentials to", CRED_FILE)


def load_tv(secure=True):
    with open(CRED_FILE) as f:
        c = json.load(f)
    port = 1926 if secure else 1925
    return TV(c["host"], c["user"], c["password"], port=port, secure=secure)


if __name__ == "__main__":
    if len(sys.argv) >= 3 and sys.argv[1] == "pair":
        pair_request(sys.argv[2])
    elif len(sys.argv) >= 3 and sys.argv[1] == "grant":
        pair_grant(sys.argv[2])
    else:
        print("usage: philips_tv.py pair <tv-ip> | grant <pin>")
