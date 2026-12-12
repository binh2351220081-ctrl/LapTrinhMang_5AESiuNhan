"""Authenticated, idempotent LAN Event Sync Server for all 5 ChronoVault WMS modules.

Receives and stores durable synchronization events from:
  - TV1 (Product / Auth / RBAC / Audit)
  - TV2 (Inbound / Suppliers - ready when merged)
  - TV3 (Outbound / Dealers / Dispatch)
  - TV4 (Inventory / Bin Matrix / Quality / Stock Audit)
  - TV5 (Dashboard / Executive Reports Export & Print)

Endpoints:
  - GET  /                          -> Live HTML Server Monitor (auto-refreshes every 3s)
  - GET  /health                    -> JSON healthcheck
  - GET  /api/v1/warehouse/stats    -> JSON event counts per module (Bearer token required)
  - GET  /api/v1/warehouse/events   -> Paginated event stream, optional ?module=TV1_PRODUCT (Bearer token required)
  - POST /api/v1/warehouse/events   -> Ingest durable event with Idempotency-Key & SHA-256 integrity (Bearer token required)
"""
from __future__ import annotations

import argparse
import hashlib
import hmac
import html
import json
import os
import sqlite3
from contextlib import contextmanager
from datetime import datetime
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qs, urlparse


def detect_module(event: dict) -> str:
    payload = event.get("payload")
    if isinstance(payload, dict):
        explicit = str(payload.get("module") or "").strip().upper()
        if explicit in {"TV1_PRODUCT", "TV2_INBOUND", "TV3_OUTBOUND", "TV4_INVENTORY", "TV5_DASHBOARD"}:
            return explicit
    etype = str(event.get("eventType") or "").upper()
    if etype.startswith(("TV1_", "PRODUCT_", "USER_", "AUTH_", "RBAC_")):
        return "TV1_PRODUCT"
    if etype.startswith(("TV2_", "INBOUND_", "SUPPLIER_", "GRN_", "PO_")):
        return "TV2_INBOUND"
    if etype.startswith(("TV4_", "INVENTORY_", "BIN_", "STOCK_AUDIT", "QUALITY_")):
        return "TV4_INVENTORY"
    if etype.startswith(("TV5_", "DASHBOARD_", "REPORT_")):
        return "TV5_DASHBOARD"
    return "TV3_OUTBOUND"


def extract_actor(event: dict) -> str:
    payload = event.get("payload")
    if isinstance(payload, dict):
        for key in ("actorName", "dispatchedBy", "receivedBy", "username", "actor"):
            val = payload.get(key)
            if isinstance(val, str) and val.strip():
                return val.strip()
    return "System"


def extract_summary(event: dict) -> str:
    payload = event.get("payload")
    if isinstance(payload, dict):
        if isinstance(payload.get("summary"), str) and payload["summary"].strip():
            return payload["summary"].strip()
        parts = []
        for key in ("orderCode", "productCode", "serialNumber", "targetBin", "newBin", "newStatus", "reportType", "quantity"):
            val = payload.get(key)
            if val is not None and str(val).strip():
                parts.append(f"{key}={val}")
        if parts:
            return " | ".join(parts[:4])
    return str(event.get("aggregateId") or "")


@contextmanager
def open_database(path: str):
    conn = sqlite3.connect(path, timeout=15)
    try:
        yield conn
    finally:
        conn.close()


def init_schema(database_path: str):
    with open_database(database_path) as conn:
        conn.execute("PRAGMA journal_mode=WAL")
        conn.execute("""CREATE TABLE IF NOT EXISTS events (
            sequence INTEGER PRIMARY KEY AUTOINCREMENT,
            event_id TEXT NOT NULL UNIQUE,
            module TEXT NOT NULL DEFAULT 'TV3_OUTBOUND',
            content_hash TEXT NOT NULL,
            envelope TEXT NOT NULL,
            received_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now'))
        )""")
        # Safe schema migration for existing tv3-events.sqlite3 databases without 'module' column
        cols = {row[1] for row in conn.execute("PRAGMA table_info(events)").fetchall()}
        if "module" not in cols:
            conn.execute("ALTER TABLE events ADD COLUMN module TEXT NOT NULL DEFAULT 'TV3_OUTBOUND'")
        # Backfill module classification for any older rows
        rows = conn.execute("SELECT sequence, envelope, module FROM events").fetchall()
        for seq, env_json, existing_mod in rows:
            try:
                parsed = json.loads(env_json)
                detected = detect_module(parsed)
                if detected != existing_mod:
                    conn.execute("UPDATE events SET module = ? WHERE sequence = ?", (detected, seq))
            except Exception:
                pass
        conn.commit()


def render_monitor_html(database_path: str) -> bytes:
    with open_database(database_path) as conn:
        counts_rows = conn.execute("SELECT module, COUNT(*) FROM events GROUP BY module").fetchall()
        recent_rows = conn.execute(
            "SELECT sequence, module, envelope, received_at FROM events ORDER BY sequence DESC LIMIT 40"
        ).fetchall()

    counts = {mod: cnt for mod, cnt in counts_rows}
    total = sum(counts.values())

    badges = {
        "TV1_PRODUCT": ("#1D4ED8", "TV1 · Sản phẩm & Hệ thống"),
        "TV2_INBOUND": ("#047857", "TV2 · Nhập kho & NCC"),
        "TV3_OUTBOUND": ("#B45309", "TV3 · Xuất kho & Đại lý"),
        "TV4_INVENTORY": ("#7C3AED", "TV4 · Kho kệ & Kiểm kê"),
        "TV5_DASHBOARD": ("#BE123C", "TV5 · Dashboard & Báo cáo"),
    }

    cards_html = []
    for key, (color, label) in badges.items():
        cards_html.append(
            f'<div class="card" style="border-top:4px solid {color}">'
            f'<div class="card-label">{html.escape(label)}</div>'
            f'<div class="card-value" style="color:{color}">{counts.get(key, 0)}</div>'
            f'</div>'
        )

    rows_html = []
    for seq, mod, env_json, received_at in recent_rows:
        try:
            ev = json.loads(env_json)
        except Exception:
            ev = {}
        color, label = badges.get(mod, ("#334155", mod))
        etype = html.escape(str(ev.get("eventType", "")))
        agg = html.escape(str(ev.get("aggregateId", "")))
        actor = html.escape(extract_actor(ev))
        summary = html.escape(extract_summary(ev))
        ts = html.escape(str(received_at))
        rows_html.append(
            f"<tr>"
            f"<td><b>#{seq}</b></td>"
            f"<td><span class='badge' style='background:{color}'>{html.escape(mod)}</span></td>"
            f"<td><code>{etype}</code></td>"
            f"<td>{agg}</td>"
            f"<td>{actor}</td>"
            f"<td>{summary}</td>"
            f"<td class='muted'>{ts}</td>"
            f"</tr>"
        )

    table_body = "".join(rows_html) if rows_html else (
        "<tr><td colspan='7' style='text-align:center;padding:24px;color:#64748B'>"
        "Chưa có sự kiện nào được đồng bộ từ Android Client.</td></tr>"
    )

    page = f"""<!doctype html>
<html lang="vi">
<head>
<meta charset="utf-8" />
<meta http-equiv="refresh" content="3" />
<title>ChronoVault WMS — Live Sync Server Monitor</title>
<style>
  body {{ font-family: 'Segoe UI', Arial, sans-serif; margin: 0; background: #F1F5F9; color: #0F172A; }}
  header {{ background: #1A2332; color: #FFF; padding: 18px 28px; border-bottom: 3px solid #D4AF37; display: flex; justify-content: space-between; align-items: center; }}
  header h1 {{ margin: 0; font-size: 20px; }}
  header .sub {{ color: #D4AF37; font-size: 12px; font-weight: 700; letter-spacing: 0.08em; }}
  .pill {{ background: #065F46; color: #D1FAE5; padding: 6px 12px; border-radius: 999px; font-size: 12px; font-weight: 600; }}
  main {{ max-width: 1240px; margin: 20px auto; padding: 0 20px; }}
  .grid {{ display: grid; grid-template-columns: repeat(auto-fit, minmax(200px, 1fr)); gap: 12px; margin-bottom: 20px; }}
  .card {{ background: #FFF; padding: 14px 16px; border-radius: 10px; box-shadow: 0 1px 4px rgba(15,23,42,.08); }}
  .card-label {{ font-size: 12px; color: #475569; font-weight: 600; }}
  .card-value {{ font-size: 26px; font-weight: 800; margin-top: 6px; }}
  .panel {{ background: #FFF; border-radius: 10px; box-shadow: 0 1px 4px rgba(15,23,42,.08); overflow: hidden; }}
  .panel-head {{ padding: 14px 18px; background: #1E293B; color: #FFF; font-weight: 700; font-size: 14px; display: flex; justify-content: space-between; }}
  table {{ width: 100%; border-collapse: collapse; font-size: 13px; }}
  th, td {{ padding: 10px 12px; text-align: left; border-bottom: 1px solid #E2E8F0; }}
  th {{ background: #F8FAFC; color: #334155; font-size: 12px; text-transform: uppercase; }}
  .badge {{ color: #FFF; padding: 3px 8px; border-radius: 6px; font-size: 11px; font-weight: 700; white-space: nowrap; }}
  code {{ background: #F1F5F9; padding: 2px 6px; border-radius: 4px; font-size: 12px; color: #0F172A; }}
  .muted {{ color: #64748B; font-size: 12px; white-space: nowrap; }}
</style>
</head>
<body>
  <header>
    <div>
      <div class="sub">CHRONOVAULT WMS · MULTI-MODULE SYNC SERVER</div>
      <h1>Trung Tâm Tiếp Nhận Sự Kiện Client – Server (5 Phân Hệ)</h1>
    </div>
    <div class="pill">● ONLINE · Tổng {total} sự kiện (tự làm mới 3s)</div>
  </header>
  <main>
    <div class="grid">{"".join(cards_html)}</div>
    <div class="panel">
      <div class="panel-head">
        <span>Nhật ký gói tin đồng bộ mới nhất từ Android Client</span>
        <span>POST /api/v1/warehouse/events</span>
      </div>
      <table>
        <thead>
          <tr><th>Seq</th><th>Phân hệ</th><th>Loại sự kiện</th><th>Mã đối tượng</th><th>Người thao tác</th><th>Chi tiết</th><th>Thời điểm nhận (UTC)</th></tr>
        </thead>
        <tbody>{table_body}</tbody>
      </table>
    </div>
  </main>
</body>
</html>"""
    return page.encode("utf-8")


def make_handler(database_path: str, token: str):
    init_schema(database_path)

    class Handler(BaseHTTPRequestHandler):
        server_version = "ChronoVaultEventJournal/2"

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

        def reply_html(self, code: int, body: bytes):
            self.send_response(code)
            self.send_header("Content-Type", "text/html; charset=utf-8")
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
            if parsed.path == "/":
                self.reply_html(200, render_monitor_html(database_path))
                return
            if parsed.path == "/health":
                self.reply(200, {
                    "success": True,
                    "service": "warehouse-event-journal",
                    "modules": ["TV1_PRODUCT", "TV2_INBOUND", "TV3_OUTBOUND", "TV4_INVENTORY", "TV5_DASHBOARD"],
                })
                return
            if parsed.path == "/api/v1/warehouse/stats":
                if not self.authorized():
                    return
                with open_database(database_path) as conn:
                    rows = conn.execute("SELECT module, COUNT(*) FROM events GROUP BY module").fetchall()
                counts = {mod: cnt for mod, cnt in rows}
                self.reply(200, {"success": True, "total": sum(counts.values()), "byModule": counts})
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
                module_filter = (query.get("module", [""])[0] or "").strip().upper()
            except ValueError:
                self.reply(400, {"success": False, "message": "Invalid cursor"})
                return
            with open_database(database_path) as conn:
                if module_filter:
                    rows = conn.execute(
                        "SELECT sequence, module, envelope, received_at FROM events WHERE sequence > ? AND module = ? ORDER BY sequence LIMIT ?",
                        (after, module_filter, limit),
                    ).fetchall()
                else:
                    rows = conn.execute(
                        "SELECT sequence, module, envelope, received_at FROM events WHERE sequence > ? ORDER BY sequence LIMIT ?",
                        (after, limit),
                    ).fetchall()
            events = [
                {"sequence": row[0], "module": row[1], "event": json.loads(row[2]), "receivedAt": row[3]}
                for row in rows
            ]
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
                module = detect_module(event)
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
                    cursor = conn.execute(
                        "INSERT INTO events(event_id, module, content_hash, envelope) VALUES (?, ?, ?, ?)",
                        (event["eventId"], module, digest, envelope),
                    )
                    sequence, duplicate = cursor.lastrowid, False
                conn.commit()
            status_label = "DUPLICATE (Idempotent ACK)" if duplicate else "NEW (Saved to SQLite WAL)"
            print(
                f"[{self._now()}] [CLIENT -> SERVER] [{module}] POST /api/v1/warehouse/events ({self._client_ip()}) -> HTTP 200 OK\n"
                f"   |- Sequence : #{sequence} [{status_label}]\n"
                f"   |- EventType: {event['eventType']} | Aggregate: {event['aggregateId']}\n"
                f"   |- Actor    : {extract_actor(event)} | {extract_summary(event)}\n"
                f"   `- SHA-256  : {digest[:16]}...",
                flush=True,
            )
            self.reply(200, {
                "success": True,
                "module": module,
                "eventId": event["eventId"],
                "sequence": sequence,
                "duplicate": duplicate,
            })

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
    init_schema(args.database)
    server = ThreadingHTTPServer((args.host, args.port), make_handler(args.database, token))
    print("=" * 72, flush=True)
    print(f"ChronoVault WMS Multi-Module Event Server READY on http://{args.host}:{args.port}", flush=True)
    print(f"  - Live Web Monitor : http://127.0.0.1:{args.port}/", flush=True)
    print(f"  - Healthcheck JSON : http://127.0.0.1:{args.port}/health", flush=True)
    print(f"  - Emulator URL     : http://10.0.2.2:{args.port}", flush=True)
    print(f"  - Modules          : TV1_PRODUCT, TV2_INBOUND, TV3_OUTBOUND, TV4_INVENTORY, TV5_DASHBOARD", flush=True)
    print(f"  - Database         : {Path(args.database).resolve()}", flush=True)
    print("=" * 72, flush=True)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close()


if __name__ == "__main__":
    main()
