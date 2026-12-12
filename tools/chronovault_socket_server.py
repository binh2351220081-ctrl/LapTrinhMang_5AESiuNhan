"""ChronoVault WMS — Standalone Multi-threaded TCP Socket Server (Pure TCP, ZERO HTTP/API).

Giao thức đóng khung nhị phân thuần TCP (AF_INET, SOCK_STREAM):
  - Mỗi khung gói tin (Frame): [4-byte Big-Endian Length][UTF-8 Command String]
  - Riêng lệnh UPLOAD_FILE gửi nối tiếp ngay sau khung lệnh là [fileSize bytes nhị phân của tệp].

Các lệnh hỗ trợ (không dùng HTTP/HTTPS/REST):
  1. PING|<token>
     -> Trả về: OK|PONG|<server_ip>:<port>|events=<N>|files=<M>
  2. SYNC_EVENT|<token>|<eventId>|<module>|<eventType>|<aggregateId>|<createdAt>|<payloadJson>
     -> Lưu bền vững vào SQLite WAL (chống trùng theo eventId + SHA-256)
     -> Trả về: OK|ACK|<eventId>|<sequence>|<NEW|DUPLICATE>
  3. UPLOAD_FILE|<token>|<module>|<actorName>|<fileName>|<fileSize>  (+ raw file bytes)
     -> Lưu tệp nhị phân xuống thư mục server_uploads/ và ghi nhật ký SQLite
     -> Trả về: OK|FILE_SAVED|<savedName>|<bytesReceived>|<sha256_prefix>
  4. GET_STATS|<token>
     -> Trả về: OK|STATS|<totalEvents>|<totalFiles>|<summaryByModule>
"""
from __future__ import annotations

import argparse
import hashlib
import hmac
import json
import os
import re
import socket
import sqlite3
import struct
import threading
from contextlib import contextmanager
from datetime import datetime
from pathlib import Path

MAX_FRAME_BYTES = 1_048_576      # 1 MB cho gói tin chuỗi
MAX_FILE_BYTES = 20 * 1024 * 1024  # 20 MB cho gói tin tệp


def now_str() -> str:
    return datetime.now().strftime("%H:%M:%S")


def detect_lan_ip() -> str:
    """Phát hiện địa chỉ IPv4 LAN thật của máy chủ để hiển thị trực quan."""
    try:
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as probe:
            probe.connect(("8.8.8.8", 80))
            return probe.getsockname()[0]
    except OSError:
        try:
            return socket.gethostbyname(socket.gethostname())
        except OSError:
            return "127.0.0.1"


def detect_module(event_type: str, explicit_module: str, payload_json: str) -> str:
    valid = {"TV1_PRODUCT", "TV2_INBOUND", "TV3_OUTBOUND", "TV4_INVENTORY", "TV5_DASHBOARD"}
    mod = (explicit_module or "").strip().upper()
    if mod in valid:
        return mod
    try:
        parsed = json.loads(payload_json)
        if isinstance(parsed, dict):
            pmod = str(parsed.get("module") or "").strip().upper()
            if pmod in valid:
                return pmod
    except Exception:
        pass
    et = (event_type or "").upper()
    if et.startswith(("TV1_", "PRODUCT_", "USER_", "AUTH_", "RBAC_")):
        return "TV1_PRODUCT"
    if et.startswith(("TV2_", "INBOUND_", "SUPPLIER_", "GRN_", "PO_")):
        return "TV2_INBOUND"
    if et.startswith(("TV4_", "INVENTORY_", "BIN_", "STOCK_AUDIT", "QUALITY_")):
        return "TV4_INVENTORY"
    if et.startswith(("TV5_", "DASHBOARD_", "REPORT_")):
        return "TV5_DASHBOARD"
    return "TV3_OUTBOUND"


def extract_actor_and_summary(payload_json: str, aggregate_id: str) -> tuple[str, str]:
    try:
        data = json.loads(payload_json)
        if isinstance(data, dict):
            actor = ""
            for key in ("actorName", "dispatchedBy", "receivedBy", "username", "actor"):
                val = data.get(key)
                if isinstance(val, str) and val.strip():
                    actor = val.strip()
                    break
            summary = str(data.get("summary") or "").strip()
            if not summary:
                parts = []
                for key in ("orderCode", "productCode", "serialNumber", "targetBin", "newBin", "newStatus", "reportType", "quantity"):
                    val = data.get(key)
                    if val is not None and str(val).strip():
                        parts.append(f"{key}={val}")
                summary = " | ".join(parts[:4]) if parts else aggregate_id
            return actor or "System", summary
    except Exception:
        pass
    return "System", aggregate_id


@contextmanager
def open_database(path: str):
    conn = sqlite3.connect(path, timeout=15)
    try:
        yield conn
    finally:
        conn.close()


def init_database(db_path: str):
    with open_database(db_path) as conn:
        conn.execute("PRAGMA journal_mode=WAL")
        conn.execute("""CREATE TABLE IF NOT EXISTS events (
            sequence INTEGER PRIMARY KEY AUTOINCREMENT,
            event_id TEXT NOT NULL UNIQUE,
            module TEXT NOT NULL,
            event_type TEXT NOT NULL,
            aggregate_id TEXT NOT NULL,
            content_hash TEXT NOT NULL,
            payload_json TEXT NOT NULL,
            client_addr TEXT NOT NULL,
            received_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now'))
        )""")
        conn.execute("""CREATE TABLE IF NOT EXISTS uploaded_files (
            file_id INTEGER PRIMARY KEY AUTOINCREMENT,
            module TEXT NOT NULL,
            actor_name TEXT NOT NULL,
            original_name TEXT NOT NULL,
            saved_path TEXT NOT NULL,
            size_bytes INTEGER NOT NULL,
            sha256 TEXT NOT NULL,
            client_addr TEXT NOT NULL,
            received_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now'))
        )""")
        conn.commit()


def recv_exact(conn: socket.socket, length: int) -> bytes:
    buf = bytearray()
    while len(buf) < length:
        chunk = conn.recv(min(65536, length - len(buf)))
        if not chunk:
            raise EOFError("Client dong ket noi dot ngot truoc khi nhan du byte")
        buf.extend(chunk)
    return bytes(buf)


def recv_frame(conn: socket.socket) -> str | None:
    try:
        header = recv_exact(conn, 4)
    except EOFError:
        return None
    (size,) = struct.unpack("!I", header)
    if size == 0 or size > MAX_FRAME_BYTES:
        raise ValueError(f"Kich thuoc goi tin chuoi khong hop le ({size} bytes)")
    raw = recv_exact(conn, size)
    return raw.decode("utf-8")


def send_frame(conn: socket.socket, message: str):
    encoded = message.encode("utf-8")
    conn.sendall(struct.pack("!I", len(encoded)) + encoded)


def sanitize_filename(name: str) -> str:
    base = Path(name).name
    cleaned = re.sub(r"[^A-Za-z0-9._-]", "_", base).strip("._")
    return cleaned or "report.csv"


class ChronoVaultSocketServer:
    def __init__(self, host: str, port: int, token: str, db_path: str, upload_dir: str):
        self.host = host
        self.port = port
        self.token = token
        self.db_path = db_path
        self.upload_dir = Path(upload_dir)
        self.upload_dir.mkdir(parents=True, exist_ok=True)
        self.lan_ip = detect_lan_ip()
        self.active_clients = 0
        self._lock = threading.Lock()
        init_database(self.db_path)

    def _authorized(self, candidate: str) -> bool:
        return hmac.compare_digest(candidate.strip().encode("utf-8"), self.token.encode("utf-8"))

    def _get_totals(self) -> tuple[int, int, dict[str, int]]:
        with open_database(self.db_path) as conn:
            event_rows = conn.execute("SELECT module, COUNT(*) FROM events GROUP BY module").fetchall()
            file_count = conn.execute("SELECT COUNT(*) FROM uploaded_files").fetchone()[0]
        by_module = {row[0]: row[1] for row in event_rows}
        return sum(by_module.values()), file_count, by_module

    def handle_client(self, client_sock: socket.socket, addr: tuple[str, int]):
        client_label = f"{addr[0]}:{addr[1]}"
        with self._lock:
            self.active_clients += 1
            current = self.active_clients
        print(f"[{now_str()}] [CONNECT] Tiep nhan ket noi TCP Socket tu Client {client_label} (Dang ket noi: {current})", flush=True)
        client_sock.settimeout(30.0)
        try:
            while True:
                frame = recv_frame(client_sock)
                if frame is None:
                    break
                response = self._dispatch_command(client_sock, client_label, frame)
                send_frame(client_sock, response)
                print(f"[{now_str()}] [SERVER -> CLIENT {client_label}] {response}", flush=True)
        except socket.timeout:
            print(f"[{now_str()}] [TIMEOUT] Client {client_label} het thoi gian cho", flush=True)
        except Exception as exc:
            print(f"[{now_str()}] [ERROR] Client {client_label}: {exc}", flush=True)
            try:
                send_frame(client_sock, f"ERR|500|{exc}")
            except Exception:
                pass
        finally:
            try:
                client_sock.close()
            except Exception:
                pass
            with self._lock:
                self.active_clients = max(0, self.active_clients - 1)
            print(f"[{now_str()}] [DISCONNECT] Dong ket noi TCP Socket voi Client {client_label}", flush=True)

    def _dispatch_command(self, client_sock: socket.socket, client_label: str, frame: str) -> str:
        parts = frame.split("|", 7)
        cmd = parts[0].strip().upper()

        if cmd == "PING":
            if len(parts) < 2 or not self._authorized(parts[1]):
                print(f"[{now_str()}] [AUTH FAILED] Client {client_label} -> PING sai Token", flush=True)
                return "ERR|401|Sai ma xac thuc Socket Token"
            total_events, total_files, _ = self._get_totals()
            print(f"[{now_str()}] [STRING PACKET] Client {client_label} -> PING (OK)", flush=True)
            return f"OK|PONG|{self.lan_ip}:{self.port}|events={total_events}|files={total_files}"

        if cmd == "GET_STATS":
            if len(parts) < 2 or not self._authorized(parts[1]):
                print(f"[{now_str()}] [AUTH FAILED] Client {client_label} -> GET_STATS sai Token", flush=True)
                return "ERR|401|Sai ma xac thuc Socket Token"
            total_events, total_files, by_module = self._get_totals()
            summary = ", ".join(f"{k}:{v}" for k, v in sorted(by_module.items())) or "Chua co su kien"
            print(f"[{now_str()}] [STRING PACKET] Client {client_label} -> GET_STATS ({total_events} su kien, {total_files} file)", flush=True)
            return f"OK|STATS|{total_events}|{total_files}|{summary}"

        if cmd == "SYNC_EVENT":
            # Format: SYNC_EVENT|token|eventId|module|eventType|aggregateId|createdAt|payloadJson
            if len(parts) < 8:
                return "ERR|400|Thieu truong trong goi tin SYNC_EVENT"
            _, req_token, event_id, raw_module, event_type, aggregate_id, created_at, payload_json = parts
            if not self._authorized(req_token):
                print(f"[{now_str()}] [AUTH FAILED] Client {client_label} -> SYNC_EVENT sai Token", flush=True)
                return "ERR|401|Sai ma xac thuc Socket Token"
            event_id = event_id.strip()
            event_type = event_type.strip()
            aggregate_id = aggregate_id.strip()
            if not event_id or not event_type:
                return "ERR|400|eventId va eventType khong duoc rong"

            module = detect_module(event_type, raw_module, payload_json)
            canonical = json.dumps(
                {
                    "eventId": event_id,
                    "module": module,
                    "eventType": event_type,
                    "aggregateId": aggregate_id,
                    "createdAt": created_at,
                    "payload": payload_json,
                },
                ensure_ascii=False,
                sort_keys=True,
            )
            digest = hashlib.sha256(canonical.encode("utf-8")).hexdigest()

            with open_database(self.db_path) as conn:
                conn.execute("BEGIN IMMEDIATE")
                existing = conn.execute(
                    "SELECT sequence, content_hash FROM events WHERE event_id = ?", (event_id,)
                ).fetchone()
                if existing:
                    if existing[1] != digest:
                        conn.rollback()
                        print(f"[{now_str()}] [CONFLICT 409] Client {client_label} -> EventId {event_id} bi sua du lieu", flush=True)
                        return "ERR|409|Event ID da ton tai voi noi dung khac (SHA-256 khong khop)"
                    sequence, status = existing[0], "DUPLICATE"
                else:
                    cursor = conn.execute(
                        "INSERT INTO events(event_id, module, event_type, aggregate_id, content_hash, payload_json, client_addr) "
                        "VALUES (?, ?, ?, ?, ?, ?, ?)",
                        (event_id, module, event_type, aggregate_id, digest, payload_json, client_label),
                    )
                    sequence, status = cursor.lastrowid, "NEW"
                conn.commit()

            actor, summary = extract_actor_and_summary(payload_json, aggregate_id)
            print(
                f"[{now_str()}] [STRING PACKET] [{module}] Client {client_label} -> SYNC_EVENT\n"
                f"   |- Sequence : #{sequence} [{status}]\n"
                f"   |- EventType: {event_type} | Aggregate: {aggregate_id}\n"
                f"   |- Actor    : {actor} | {summary}\n"
                f"   `- SHA-256  : {digest[:16]}...",
                flush=True,
            )
            return f"OK|ACK|{event_id}|{sequence}|{status}"

        if cmd == "UPLOAD_FILE":
            # Format: UPLOAD_FILE|token|module|actorName|fileName|fileSize (+ raw binary bytes)
            file_parts = frame.split("|", 5)
            if len(file_parts) < 6:
                return "ERR|400|Thieu truong trong goi tin UPLOAD_FILE"
            _, req_token, raw_module, actor_name, file_name, size_str = file_parts
            if not self._authorized(req_token):
                print(f"[{now_str()}] [AUTH FAILED] Client {client_label} -> UPLOAD_FILE sai Token", flush=True)
                return "ERR|401|Sai ma xac thuc Socket Token"
            try:
                file_size = int(size_str.strip())
            except ValueError:
                return "ERR|400|Kich thuoc file khong hop le"
            if file_size <= 0 or file_size > MAX_FILE_BYTES:
                return f"ERR|400|Kich thuoc file vuot gioi han ({file_size} bytes)"

            file_bytes = recv_exact(client_sock, file_size)
            sha256_hex = hashlib.sha256(file_bytes).hexdigest()
            safe_name = sanitize_filename(file_name)
            stamp = datetime.now().strftime("%Y%m%d_%H%M%S")
            saved_name = f"{stamp}_{safe_name}"
            saved_path = self.upload_dir / saved_name
            saved_path.write_bytes(file_bytes)

            module = detect_module("", raw_module, "{}")
            with open_database(self.db_path) as conn:
                conn.execute(
                    "INSERT INTO uploaded_files(module, actor_name, original_name, saved_path, size_bytes, sha256, client_addr) "
                    "VALUES (?, ?, ?, ?, ?, ?, ?)",
                    (module, actor_name.strip() or "System", safe_name, str(saved_path), len(file_bytes), sha256_hex, client_label),
                )
                conn.commit()

            print(
                f"[{now_str()}] [FILE PACKET] [{module}] Client {client_label} -> UPLOAD_FILE\n"
                f"   |- File goc : {safe_name} ({len(file_bytes):,} bytes)\n"
                f"   |- Nguoi gui: {actor_name.strip() or 'System'}\n"
                f"   |- Luu tai  : {saved_path.resolve()}\n"
                f"   `- SHA-256  : {sha256_hex[:16]}...",
                flush=True,
            )
            return f"OK|FILE_SAVED|{saved_name}|{len(file_bytes)}|{sha256_hex[:16]}"

        return f"ERR|400|Lenh Socket khong duoc ho tro: {cmd}"

    def serve_forever(self):
        server_sock = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        server_sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        server_sock.bind((self.host, self.port))
        server_sock.listen(32)
        server_sock.settimeout(0.5)

        print("=" * 74, flush=True)
        print("  CHRONOVAULT WMS - STANDALONE TCP SOCKET SERVER (THUAN TCP, KHONG HTTP)", flush=True)
        print("=" * 74, flush=True)
        print(f"  * Giao thuc      : Raw TCP Socket (AF_INET / SOCK_STREAM)", flush=True)
        print(f"  * Bind Socket    : {self.host}:{self.port}", flush=True)
        print(f"  * IP LAN May chu : {self.lan_ip}:{self.port}  (Dung cho dien thoai that cung Wi-Fi)", flush=True)
        print(f"  * IP Emulator    : 10.0.2.2:{self.port}       (Dung cho may ao Android Studio)", flush=True)
        print(f"  * CSDL SQLite    : {Path(self.db_path).resolve()}", flush=True)
        print(f"  * Thu muc File   : {self.upload_dir.resolve()}", flush=True)
        print(f"  * Goi tin ho tro : PING | SYNC_EVENT (chuoi) | UPLOAD_FILE (tep) | GET_STATS", flush=True)
        print("=" * 74, flush=True)
        print(f"[{now_str()}] [READY] Dang lang nghe ket noi TCP Socket tu Android Client...", flush=True)

        try:
            while True:
                try:
                    client_sock, addr = server_sock.accept()
                except socket.timeout:
                    continue
                worker = threading.Thread(
                    target=self.handle_client,
                    args=(client_sock, addr),
                    daemon=True,
                )
                worker.start()
        except KeyboardInterrupt:
            print(f"\n[{now_str()}] [STOP] Dang dong TCP Socket Server...", flush=True)
        finally:
            server_sock.close()


def main():
    parser = argparse.ArgumentParser(description="ChronoVault WMS Standalone TCP Socket Server")
    parser.add_argument("--host", default="0.0.0.0")
    parser.add_argument("--port", type=int, default=9090)
    parser.add_argument("--database", default="chronovault-server.sqlite3")
    parser.add_argument("--uploads", default="server_uploads")
    args = parser.parse_args()

    token = os.environ.get("CHRONOVAULT_SYNC_TOKEN", "").strip() or "chronovault-demo-2026"
    server = ChronoVaultSocketServer(
        host=args.host,
        port=args.port,
        token=token,
        db_path=args.database,
        upload_dir=args.uploads,
    )
    server.serve_forever()


if __name__ == "__main__":
    main()

