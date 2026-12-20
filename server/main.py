#!/usr/bin/env python3
# X Messenger MVP server — standard library only (Termux/Android friendly)
import os, json, sqlite3, base64, hashlib, hmac, secrets, time
from datetime import datetime, timezone
import urllib.request
import urllib.parse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse, parse_qs, unquote

DB = os.getenv("XM_DB", "xmessenger.db")
SECRET = os.getenv("XM_SECRET") or open(os.path.expanduser("~/.xmessenger_secret")).read().strip()
TOKEN_SECONDS = 72 * 3600
CODE_SECONDS = 300

LOGIN_MAX_ATTEMPTS = 5
LOGIN_WINDOW_SECONDS = 300
login_attempts = {}

def connect():
    c = sqlite3.connect(DB)
    c.row_factory = sqlite3.Row
    return c

def init_db():
    with connect() as c:
        c.execute("""CREATE TABLE IF NOT EXISTS users (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            username TEXT UNIQUE NOT NULL,
            password_hash TEXT NOT NULL,
            created_at TEXT NOT NULL
        )""")

        columns = [row["name"] for row in c.execute("PRAGMA table_info(users)").fetchall()]

        for name in ("first_name", "last_name", "bio", "avatar"):
            if name not in columns:
                c.execute(f"ALTER TABLE users ADD COLUMN {name} TEXT NOT NULL DEFAULT ''")

        for name in ("google_sub", "google_email"):
            if name not in columns:
                c.execute(f"ALTER TABLE users ADD COLUMN {name} TEXT")

        c.execute("CREATE UNIQUE INDEX IF NOT EXISTS idx_users_google_sub ON users(google_sub) WHERE google_sub IS NOT NULL")

        if "phone" not in columns:
            c.execute("ALTER TABLE users ADD COLUMN phone TEXT")

        c.execute("CREATE UNIQUE INDEX IF NOT EXISTS idx_users_phone ON users(phone) WHERE phone IS NOT NULL")

        c.execute("""CREATE TABLE IF NOT EXISTS messages (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            sender_id INTEGER NOT NULL,
            recipient_id INTEGER NOT NULL,
            body TEXT NOT NULL,
            created_at TEXT NOT NULL
        )""")

        c.execute("""CREATE TABLE IF NOT EXISTS phone_codes (
            phone TEXT PRIMARY KEY,
            code_hash TEXT NOT NULL,
            expires_at INTEGER NOT NULL,
            attempts INTEGER NOT NULL DEFAULT 0
        )""")

        c.execute("""CREATE TABLE IF NOT EXISTS verified_phones (
            phone TEXT PRIMARY KEY,
            expires_at INTEGER NOT NULL
        )""")

init_db()

def b64e(b):
    return base64.urlsafe_b64encode(b).rstrip(b"=").decode()

def b64d(s):
    return base64.urlsafe_b64decode(s + "=" * (-len(s) % 4))

def hash_password(password):
    salt = secrets.token_bytes(16)
    dk = hashlib.pbkdf2_hmac("sha256", password.encode(), salt, 310000)
    return b64e(salt) + "$" + b64e(dk)

def verify_password(password, stored):
    try:
        a, b = stored.split("$", 1)
        return hmac.compare_digest(hashlib.pbkdf2_hmac("sha256", password.encode(), b64d(a), 310000), b64d(b))
    except Exception:
        return False

GOOGLE_WEB_CLIENT_ID = "338896934198-bfcgg6gvdusptm2bm8la1srsgp71miat.apps.googleusercontent.com"

def make_token(uid):
    payload = b64e(json.dumps({"sub": int(uid), "exp": int(time.time()) + TOKEN_SECONDS}, separators=(",", ":")).encode())
    sig = b64e(hmac.new(SECRET.encode(), payload.encode(), hashlib.sha256).digest())
    return payload + "." + sig

def verify_google_token(id_token):
    url = "https://oauth2.googleapis.com/tokeninfo"
    params = urllib.parse.urlencode({"id_token": id_token})
    request = urllib.request.Request(url + "?" + params)

    with urllib.request.urlopen(request, timeout=15) as response:
        info = json.loads(response.read().decode("utf-8"))

    if info.get("aud") != GOOGLE_WEB_CLIENT_ID:
        raise ValueError("Неверный Google Client ID")

    if info.get("iss") not in ("accounts.google.com", "https://accounts.google.com"):
        raise ValueError("Недействительный издатель токена")

    if info.get("email_verified") not in (True, "true"):
        raise ValueError("Google email не подтверждён")

    if int(info.get("exp", "0")) < int(time.time()):
        raise ValueError("Срок Google-токена истёк")

    if not info.get("sub") or not info.get("email"):
        raise ValueError("В Google-токене отсутствуют данные аккаунта")

    return info

def read_token(token):
    try:
        payload, sig = token.split(".", 1)
        expected = hmac.new(SECRET.encode(), payload.encode(), hashlib.sha256).digest()
        if not hmac.compare_digest(expected, b64d(sig)):
            return None
        data = json.loads(b64d(payload))
        if data["exp"] < int(time.time()):
            return None
        return int(data["sub"])
    except Exception:
        return None

def login_rate_limited(ip):
    now = time.time()
    attempts = [t for t in login_attempts.get(ip, []) if now - t < LOGIN_WINDOW_SECONDS]
    login_attempts[ip] = attempts
    return len(attempts) >= LOGIN_MAX_ATTEMPTS


def record_login_failure(ip):
    now = time.time()
    attempts = [t for t in login_attempts.get(ip, []) if now - t < LOGIN_WINDOW_SECONDS]
    attempts.append(now)
    login_attempts[ip] = attempts


def clear_login_failures(ip):
    login_attempts.pop(ip, None)


class Handler(BaseHTTPRequestHandler):
    def log_message(self, fmt, *args):
        print("%s - %s" % (self.address_string(), fmt % args))

    def send_json(self, code, data):
        raw = json.dumps(data, ensure_ascii=False).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(raw)))
        self.send_header("Access-Control-Allow-Origin", "*")
        self.send_header("Access-Control-Allow-Headers", "Authorization, Content-Type")
        self.send_header("Access-Control-Allow-Methods", "GET, POST, OPTIONS")
        self.end_headers()
        self.wfile.write(raw)

    def do_OPTIONS(self):
        self.send_json(200, {"ok": True})

    def body_json(self, max_size=10000):
        length = self.headers.get("Content-Length")
        if length is None or not length.isdigit():
            raise ValueError("Некорректный размер запроса")
        n = int(length)
        if n <= 0 or n > max_size:
            raise ValueError("Недопустимый размер запроса")
        raw = self.rfile.read(n)
        if len(raw) != n:
            raise ValueError("Неполный запрос")
        data = json.loads(raw.decode("utf-8"))
        if not isinstance(data, dict):
            raise ValueError("Ожидается JSON-объект")
        return data

    def auth_user(self):

        auth = self.headers.get("Authorization", "")
        if not auth.startswith("Bearer "):
            return None
        uid = read_token(auth[7:])
        if uid is None:
            return None
        with connect() as c:
            row = c.execute("SELECT id, username, first_name, last_name, bio, avatar, phone FROM users WHERE id=?", (uid,)).fetchone()
        return dict(row) if row else None

    def do_GET(self):
        u = urlparse(self.path)
        path = u.path
        qs = parse_qs(u.query)
        if path == "/":
            return self.send_json(200, {"app":"X Messenger", "status":"online", "version":"0.2.0"})
        user = self.auth_user()
        if not user:
            return self.send_json(401, {"detail":"Требуется вход"})
        if path == "/me":
            return self.send_json(200, user)
        if path == "/users":
            q = qs.get("q", [""])[0].strip().lower()
            with connect() as c:
                rows = c.execute("SELECT id, username FROM users WHERE username LIKE ? AND id != ? ORDER BY username LIMIT 50", (f"%{q}%", user["id"])).fetchall()
            return self.send_json(200, [dict(x) for x in rows])
        if path == "/chats":
            with connect() as c:
                rows = c.execute("""
                    SELECT u.id, u.username,
                    (SELECT body FROM messages m WHERE (m.sender_id=u.id AND m.recipient_id=?) OR (m.sender_id=? AND m.recipient_id=u.id) ORDER BY m.id DESC LIMIT 1) AS last_message,
                    (SELECT created_at FROM messages m WHERE (m.sender_id=u.id AND m.recipient_id=?) OR (m.sender_id=? AND m.recipient_id=u.id) ORDER BY m.id DESC LIMIT 1) AS last_time
                    FROM users u WHERE u.id != ? AND EXISTS (
                    SELECT 1 FROM messages m WHERE (m.sender_id=u.id AND m.recipient_id=?) OR (m.sender_id=? AND m.recipient_id=u.id))
                    ORDER BY last_time DESC
                """, (user["id"],user["id"],user["id"],user["id"],user["id"],user["id"],user["id"])).fetchall()
            return self.send_json(200, [dict(x) for x in rows])
        if path.startswith("/messages/"):
            name = unquote(path[len("/messages/"):]).strip().lower()
            after = int(qs.get("after", ["0"])[0])
            with connect() as c:
                other = c.execute("SELECT id FROM users WHERE username=?", (name,)).fetchone()
                if not other:
                    return self.send_json(404, {"detail":"Пользователь не найден"})
                rows = c.execute("""
                    SELECT m.id, s.username AS sender, r.username AS recipient, m.body, m.created_at
                    FROM messages m JOIN users s ON s.id=m.sender_id JOIN users r ON r.id=m.recipient_id
                    WHERE ((m.sender_id=? AND m.recipient_id=?) OR (m.sender_id=? AND m.recipient_id=?)) AND m.id>?
                    ORDER BY m.id ASC LIMIT 300
                """, (user["id"],other["id"],other["id"],user["id"],after)).fetchall()
            return self.send_json(200, [dict(x) for x in rows])
        return self.send_json(404, {"detail":"Маршрут не найден"})

    def request_code(self, data):
        phone = str(data.get("phone", "")).strip()
        digits = "".join(ch for ch in phone if ch.isdigit())

        if len(digits) < 10 or len(digits) > 15:
            return self.send_json(400, {"detail": "Неверный номер телефона"})

        with connect() as c:
            existing = c.execute(
                "SELECT expires_at FROM phone_codes WHERE phone=?",
                (digits,)
            ).fetchone()

            if existing and existing["expires_at"] > int(time.time()):
                return self.send_json(429, {"detail": "Код уже отправлен. Повторите запрос через 5 минут"})

            code = f"{secrets.randbelow(100000):05d}"
            code_hash = hashlib.sha256(code.encode()).hexdigest()
            expires = int(time.time()) + CODE_SECONDS

            c.execute(
                "INSERT OR REPLACE INTO phone_codes(phone, code_hash, expires_at, attempts) VALUES(?,?,?,0)",
                (digits, code_hash, expires)
            )

        print(f"Код XMessenger для +{digits}: {code}", flush=True)
        return self.send_json(200, {"ok": True, "detail": "Код создан"})

    def verify_code(self, data):
        phone = str(data.get("phone", "")).strip()
        digits = "".join(ch for ch in phone if ch.isdigit())
        code = str(data.get("code", "")).strip()

        with connect() as c:
            row = c.execute(
                "SELECT code_hash, expires_at, attempts FROM phone_codes WHERE phone=?",
                (digits,)
            ).fetchone()

            if not row:
                return self.send_json(400, {"detail": "Сначала запросите код"})

            if row["expires_at"] < int(time.time()) or row["attempts"] >= 5:
                c.execute("DELETE FROM phone_codes WHERE phone=?", (digits,))
                return self.send_json(400, {"detail": "Код истёк. Запросите новый"})

            expected = hashlib.sha256(code.encode()).hexdigest()
            if not hmac.compare_digest(expected, row["code_hash"]):
                c.execute(
                    "UPDATE phone_codes SET attempts=attempts+1 WHERE phone=?",
                    (digits,)
                )
                return self.send_json(400, {"detail": "Неверный код"})

            c.execute(
                "INSERT OR REPLACE INTO verified_phones(phone, expires_at) VALUES(?, ?)",
                (digits, int(time.time()) + 600)
            )
            c.execute("DELETE FROM phone_codes WHERE phone=?", (digits,))

        return self.send_json(200, {"ok": True, "verified": True})
    def do_POST(self):
        path = urlparse(self.path).path
        if urlparse(self.path).path == "/auth/google":
            try:
                data = self.body_json()
                info = verify_google_token(str(data.get("id_token", "")))

                google_sub = info["sub"]
                email = info["email"].strip().lower()

                with connect() as c:
                    row = c.execute(
                        "SELECT id, username FROM users WHERE google_sub=?",
                        (google_sub,)
                    ).fetchone()

                    if not row:
                        base = email.split("@")[0].lower()
                        base = "".join(ch for ch in base if ch.isalnum() or ch == "_")
                        base = (base[:16] or "google_user")

                        username = base
                        while c.execute(
                            "SELECT id FROM users WHERE username=?",
                            (username,)
                        ).fetchone():
                            username = base[:16] + "_" + secrets.token_hex(3)

                        now = datetime.now(timezone.utc).isoformat()
                        cur = c.execute(
                            """INSERT INTO users
                            (username, password_hash, created_at, first_name,
                             last_name, google_sub, google_email)
                            VALUES (?, ?, ?, ?, ?, ?, ?)""",
                            (
                                username,
                                hash_password(secrets.token_urlsafe(32)),
                                now,
                                info.get("given_name", "")[:40],
                                info.get("family_name", "")[:40],
                                google_sub,
                                email
                            )
                        )
                        uid = cur.lastrowid
                    else:
                        uid = row["id"]
                        username = row["username"]
                        c.execute(
                            "UPDATE users SET google_email=? WHERE id=?",
                            (email, uid)
                        )

                return self.send_json(200, {
                    "token": make_token(uid),
                    "user": {"id": uid, "username": username}
                })

            except Exception as e:
                print("GOOGLE AUTH ERROR:", repr(e), flush=True)
                return self.send_json(401, {
                    "detail": "Не удалось войти через Google. Проверьте аккаунт и соединение."
                })
        try:
            data = self.body_json(1400000 if path == "/avatar" else 10000)
        except Exception:
            return self.send_json(400, {"detail":"Некорректный JSON"})
        if path == "/request-code":
            return self.request_code(data)

        if path == "/verify-code":
            return self.verify_code(data)
        if path in ("/register", "/login"):
            ip = self.client_address[0]
            if path == "/login" and login_rate_limited(ip):
                return self.send_json(429, {"detail": "Слишком много попыток входа. Повторите через 5 минут"})
            username = str(data.get("username", "")).strip().lower()
            password = str(data.get("password", ""))
            if len(username) < 3 or len(username) > 24 or not all(ch.isalnum() or ch == "_" for ch in username):
                return self.send_json(400, {"detail":"Имя: 3–24 символа, латинские буквы, цифры или _"})
            if len(password) < 6 or len(password) > 72:
                return self.send_json(400, {"detail":"Пароль должен содержать от 6 до 72 символов"})
            with connect() as c:
                if path == "/register":
                    phone = "".join(ch for ch in str(data.get("phone", "")) if ch.isdigit())
                    if not phone:
                        return self.send_json(400, {"detail": "Укажите номер телефона"})
                    verified = c.execute(
                        "SELECT expires_at FROM verified_phones WHERE phone=?",
                        (phone,)
                    ).fetchone()
                    if not verified or verified["expires_at"] < int(time.time()):
                        return self.send_json(403, {"detail": "Сначала подтвердите номер телефона"})
                    if c.execute("SELECT id FROM users WHERE phone=?", (phone,)).fetchone():
                        return self.send_json(409, {"detail": "Этот номер уже зарегистрирован"})
                    first_name = str(data.get("first_name", "")).strip()[:40]
                    last_name = str(data.get("last_name", "")).strip()[:40]
                    try:
                        cur = c.execute(
                            "INSERT INTO users(username,password_hash,created_at,first_name,last_name,phone) VALUES(?,?,?,?,?,?)",
                            (username, hash_password(password), datetime.now(timezone.utc).isoformat(), first_name, last_name, phone))
                        uid = cur.lastrowid
                        c.execute("DELETE FROM verified_phones WHERE phone=?", (phone,))
                    except sqlite3.IntegrityError:
                        return self.send_json(409, {"detail":"Это имя пользователя уже занято"})
                else:
                    row = c.execute("SELECT id,password_hash FROM users WHERE username=?", (username,)).fetchone()
                    if not row or not verify_password(password, row["password_hash"]):
                        record_login_failure(ip)
                        return self.send_json(401, {"detail":"Неверное имя пользователя или пароль"})
                    clear_login_failures(ip)
                    uid = row["id"]
            return self.send_json(200, {"token":make_token(uid), "user":{"id":uid,"username":username}})
        user = self.auth_user()
        if not user:
            return self.send_json(401, {"detail":"Требуется вход"})

        if path == "/avatar":
            avatar = str(data.get("avatar", ""))
            prefixes = (
                "data:image/jpeg;base64,",
                "data:image/png;base64,",
                "data:image/webp;base64,"
            )
            if not avatar.startswith(prefixes):
                return self.send_json(400, {"detail": "Поддерживаются JPG, PNG и WebP"})
            try:
                header, encoded = avatar.split(",", 1)
                raw = base64.b64decode(encoded, validate=True)
            except Exception:
                return self.send_json(400, {"detail": "Некорректное изображение"})
            if len(raw) > 1024 * 1024:
                return self.send_json(413, {"detail": "Фото должно быть не больше 1 МБ"})
            valid = (
                (header.startswith("data:image/jpeg") and raw.startswith(b"\xff\xd8\xff"))
                or (header.startswith("data:image/png") and raw.startswith(b"\x89PNG\r\n\x1a\n"))
                or (header.startswith("data:image/webp") and raw.startswith(b"RIFF") and raw[8:12] == b"WEBP")
            )
            if not valid:
                return self.send_json(400, {"detail": "Формат изображения не соответствует файлу"})
            with connect() as c:
                c.execute("UPDATE users SET avatar=? WHERE id=?", (avatar, user["id"]))
            return self.send_json(200, {"ok": True, "avatar": avatar})

        if path == "/profile":
            first_name = str(data.get("first_name", "")).strip()[:40]
            last_name = str(data.get("last_name", "")).strip()[:40]
            bio = str(data.get("bio", "")).strip()[:160]
            with connect() as c:
                c.execute(
                    "UPDATE users SET first_name=?, last_name=?, bio=? WHERE id=?",
                    (first_name, last_name, bio, user["id"])
                )
                row = c.execute(
                    "SELECT id, username, first_name, last_name, bio, avatar FROM users WHERE id=?",
                    (user["id"],)
                ).fetchone()
            return self.send_json(200, dict(row))
        if path == "/messages":
            recipient_name = str(data.get("to_username", "")).strip().lower()
            body = str(data.get("body", "")).strip()
            if not body or len(body) > 4000:
                return self.send_json(400, {"detail":"Сообщение должно содержать 1–4000 символов"})
            with connect() as c:
                recipient = c.execute("SELECT id FROM users WHERE username=?", (recipient_name,)).fetchone()
                if not recipient:
                    return self.send_json(404, {"detail":"Получатель не найден"})
                if recipient["id"] == user["id"]:
                    return self.send_json(400, {"detail":"Нельзя отправить сообщение самому себе"})
                cur = c.execute("INSERT INTO messages(sender_id,recipient_id,body,created_at) VALUES(?,?,?,?)",
                    (user["id"], recipient["id"], body, datetime.now(timezone.utc).isoformat()))
            return self.send_json(200, {"id":cur.lastrowid,"ok":True})
        return self.send_json(404, {"detail":"Маршрут не найден"})

if __name__ == "__main__":
    host, port = "0.0.0.0", 8000
    print("X Messenger server 0.2.0")
    print(f"Открой на этом телефоне: http://127.0.0.1:{port}")
    print(f"API документации нет; проверка: http://127.0.0.1:{port}/")
    print("Остановить сервер: Ctrl+C")
    ThreadingHTTPServer((host, port), Handler).serve_forever()
