"""Small authenticated, idempotent LAN event journal for the TV3 warehouse demo.

This is an event journal, not a central inventory allocator. It deliberately does not
claim to resolve stock conflicts between independent offline Room databases.
"""
from __future__ import annotations

import argparse
import hashlib
import hmac
import json
import os
from datetime import datetime
from pathlib import Path
import sqlite3
from contextlib import contextmanager
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse


@contextmanager
def open_database(path: str):
    conn = sqlite3.connect(path, timeout=15)
    try:
        yield conn
    finally:
        conn.close()


def make_handler(database_path: str, token: str):
    with open_database(database_path) as conn:
        conn.execute("PRAGMA journal_mode=WAL")
        conn.execute("""CREATE TABLE IF NOT EXISTS events (
            sequence INTEGER PRIMARY KEY AUTOINCREMENT,
            event_id TEXT NOT NULL UNIQUE,
            content_hash TEXT NOT NULL,
            envelope TEXT NOT NULL,
            received_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now'))
        )""")
        conn.commit()

    class Handler(BaseHTTPRequestHandler):
        server_version = "ChronoVaultEventJournal/1"

        def _now(self) -> str:
            return datetime.now().strftime("%H:%M:%S")

        def _client_ip(self) -> str:
            return self.client_address[0] if self.client_address else "unknown"

        def log_message(self, format, *args):
            # Print concise HTTP access log without leaking Authorization tokens.
            msg = format % args if args else str(format)
            print(f"[{self._now()}] [HTTP] {self._client_ip()} - {msg}", flush=True)

        def reply(self, code: int, value: dict):
            body = json.dumps(value, ensure_ascii=False, allow_nan=False).encode("utf-8")
            self.send_response(code)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(body)))
            self.send_header("Cache-Control", "no-store")
            self.end_headers()
            self.wfile.write(body)

        def authorized(self) -> bool:
            incoming = self.headers.get("Authorization", "")
            if not hmac.compare_digest(incoming.encode(), ("Bearer " + token).encode()):
                print(f"[{self._now()}] [AUTH FAILED] {self._client_ip()} -> {self.command} {self.path} (HTTP 401)", flush=True)
                self.reply(401, {"success": False, "message": "Authentication required"})
                return False
            return True

        def do_GET(self):
            parsed = urlparse(self.path)
            if parsed.path == "/health":
                self.reply(200, {"success": True, "service": "warehouse-event-journal"})
                return
            if parsed.path != "/api/v1/warehouse/events":
                self.reply(404, {"success": False, "message": "Not found"})
                return
            if not self.authorized():
                return
            try:
                query = parse_qs(parsed.query)
                after = max(0, int(query.get("after", ["0"])[0]))
                limit = min(100, max(1, int(query.get("limit", ["100"])[0])))
            except ValueError:
                self.reply(400, {"success": False, "message": "Invalid cursor"})
                return
            with open_database(database_path) as conn:
                rows = conn.execute("SELECT sequence, envelope, received_at FROM events WHERE sequence > ? ORDER BY sequence LIMIT ?", (after, limit)).fetchall()
            events = [{"sequence": row[0], "event": json.loads(row[1]), "receivedAt": row[2]} for row in rows]
            print(f"[{self._now()}] [SERVER -> CLIENT] GET /api/v1/warehouse/events -> tra ve {len(events)} su kien", flush=True)
            self.reply(200, {"success": True, "events": events, "nextCursor": rows[-1][0] if rows else after})

        def do_POST(self):
            if urlparse(self.path).path != "/api/v1/warehouse/events":
                self.reply(404, {"success": False, "message": "Not found"})
                return
            if not self.authorized():
                return
            try:
                length = int(self.headers.get("Content-Length", "0"))
                if not 0 < length <= 1_048_576:
                    raise ValueError("Invalid content length")
                def no_constant(value):
                    raise ValueError("Non-finite JSON number")
                event = json.loads(self.rfile.read(length), parse_constant=no_constant)
                if not isinstance(event, dict):
                    raise ValueError("JSON object required")
                for field in ("eventId", "eventType", "aggregateId", "createdAt"):
                    if not isinstance(event.get(field), str) or not event[field].strip() or len(event[field]) > 200:
                        raise ValueError("Missing or invalid " + field)
                if not isinstance(event.get("payload"), (dict, list)):
                    raise ValueError("Object or array payload required")
                if self.headers.get("Idempotency-Key") != event["eventId"]:
                    raise ValueError("Idempotency-Key must match eventId")
                envelope = json.dumps(event, ensure_ascii=False, allow_nan=False, sort_keys=True, separators=(",", ":"))
                digest = hashlib.sha256(envelope.encode()).hexdigest()
            except (ValueError, TypeError, UnicodeError) as error:
                self.reply(400, {"success": False, "message": str(error)})
                return
            with open_database(database_path) as conn:
                conn.execute("BEGIN IMMEDIATE")
                previous = conn.execute("SELECT sequence, content_hash FROM events WHERE event_id = ?", (event["eventId"],)).fetchone()
                if previous:
                    if previous[1] != digest:
                        self.reply(409, {"success": False, "message": "Event ID already used for different data"})
                        return
                    sequence, duplicate = previous[0], True
                else:
                    cursor = conn.execute("INSERT INTO events(event_id, content_hash, envelope) VALUES (?, ?, ?)", (event["eventId"], digest, envelope))
                    sequence, duplicate = cursor.lastrowid, False
                conn.commit()
            status_label = "DUPLICATE (Idempotent ACK)" if duplicate else "NEW (Saved to SQLite WAL)"
            print(
                f"[{self._now()}] [CLIENT -> SERVER] POST /api/v1/warehouse/events ({self._client_ip()}) -> HTTP 200 OK\n"
                f"   |- Sequence : #{sequence} [{status_label}]\n"
                f"   |- EventType: {event['eventType']} | Aggregate: {event['aggregateId']}\n"
                f"   |- EventId  : {event['eventId']}\n"
                f"   `- SHA-256  : {digest[:16]}...",
                flush=True,
            )
            self.reply(200, {"success": True, "eventId": event["eventId"], "sequence": sequence, "duplicate": duplicate})

    return Handler


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--host", default="127.0.0.1")
    parser.add_argument("--port", type=int, default=8080)
    parser.add_argument("--database", default="tv3-events.sqlite3")
    args = parser.parse_args()
    token = os.environ.get("CHRONOVAULT_SYNC_TOKEN", "").strip()
    if not token:
        parser.error("Set CHRONOVAULT_SYNC_TOKEN to a nonempty private token before starting.")
    Path(args.database).resolve().parent.mkdir(parents=True, exist_ok=True)
    with open_database(args.database):
        pass
    server = ThreadingHTTPServer((args.host, args.port), make_handler(args.database, token))
    print("=" * 68, flush=True)
    print(f"ChronoVault WMS Event Server READY on http://{args.host}:{args.port}", flush=True)
    print(f"  - Healthcheck : http://127.0.0.1:{args.port}/health", flush=True)
    print(f"  - Emulator URL: http://10.0.2.2:{args.port}", flush=True)
    print(f"  - Database    : {Path(args.database).resolve()}", flush=True)
    print("=" * 68, flush=True)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close()


if __name__ == "__main__":
    main()
