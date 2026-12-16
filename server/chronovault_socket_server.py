"""Standalone TCP Socket Server cho hệ thống ChronoVault WMS (Nhóm 5 AE Siêu Nhân).

Đặc điểm kiến trúc:
  - Hoạt động hoàn toàn bằng TCP Socket thuần (socket.AF_INET, socket.SOCK_STREAM).
  - Tuyệt đối KHÔNG sử dụng HTTP, HTTPS, REST API hay microservice.
  - Hiển thị rõ địa chỉ IP máy chủ, Socket phục vụ (IP:Port, Socket FD) và danh sách Client kết nối.
  - Tiếp nhận, xử lý và trả kết quả cho cả gói tin chuỗi (PING, lệnh/chuỗi văn bản, sự kiện JSON)
    lẫn gói tin file nhị phân (tên file, kích thước, kiểm tra toàn vẹn SHA-256, lưu trữ).

Giao thức đóng khung gói tin CVLT (big-endian):
  [4 bytes Magic "CVLT"] [1 byte Type] [4 bytes HeaderLen] [8 bytes PayloadLen]
  [HeaderLen bytes UTF-8 JSON] [PayloadLen bytes dữ liệu nhị phân]
"""
from __future__ import annotations

import argparse
import errno
import hashlib
import hmac
import json
import os
import queue
import re
import socket
import sqlite3
import struct
import threading
import time
from collections import deque
from contextlib import contextmanager
from datetime import datetime
from pathlib import Path

MAGIC = b"CVLT"
HEADER_STRUCT = struct.Struct("!4sBIQ")

PKT_PING = 0x01
PKT_STRING_EVENT = 0x02
PKT_STRING_COMMAND = 0x03
PKT_FILE_UPLOAD = 0x04
PKT_RESPONSE = 0x10

MAX_HEADER_BYTES = 16 * 1024 * 1024
MAX_CONTROL_HEADER_BYTES = 256 * 1024
MAX_PAYLOAD_BYTES = 50 * 1024 * 1024
MAX_TOTAL_UPLOAD_BYTES = 512 * 1024 * 1024
MAX_CONCURRENT_CLIENTS = 64
MAX_CLIENTS_PER_IP = 16
MAX_AUTH_FAILURES = 3
FRAME_READ_DEADLINE_SEC = 30.0
ALLOWED_FILE_EXTENSIONS = {".csv", ".txt", ".json", ".log"}
SAFE_FILENAME_RE = re.compile(r"^[A-Za-z0-9._-]{1,120}$")
SHA256_RE = re.compile(r"^[0-9a-f]{64}$")
ALLOWED_ROLES = {"SYSTEM_ADMIN", "STORE_OWNER", "WAREHOUSE_MANAGER", "OPERATIONS_STAFF", "ACCOUNTANT", "SYSTEM_MIGRATION", ""}
DEFAULT_PORT = 9090
DEFAULT_TOKEN = "CHRONOVAULT_SOCKET_2026"


def sanitize_log_text(value: str, max_len: int = 240) -> str:
    cleaned = re.sub(r"[\x00-\x1f\x7f-\x9f]+", " ", value).strip()
    return cleaned[:max_len]


def reject_json_constant(const: str):
    raise ValueError(f"Giá trị số JSON không hợp lệ: {const}")


def detect_lan_ips() -> list[str]:
    ips: list[str] = []
    # Xác định IP định tuyến mặc định trong LAN mà không gửi gói tin thật ra mạng
    try:
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as probe:
            probe.connect(("8.8.8.8", 80))
            lan_ip = probe.getsockname()[0]
            if lan_ip and not lan_ip.startswith("127."):
                ips.append(lan_ip)
    except OSError as exc:
        print(f"[WARN] Không xác định được IP định tuyến LAN ({exc}); thử quét hostname.", flush=True)

    try:
        hostname = socket.gethostname()
        for info in socket.getaddrinfo(hostname, None, socket.AF_INET):
            ip = info[4][0]
            if ip and not ip.startswith("127.") and ip not in ips:
                ips.append(ip)
    except OSError as exc:
        print(f"[WARN] Không truy vấn được IP hostname ({exc}).", flush=True)

    if not ips:
        ips.append("127.0.0.1")
    return ips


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
        conn.execute(
            """CREATE TABLE IF NOT EXISTS events (
                sequence INTEGER PRIMARY KEY AUTOINCREMENT,
                event_id TEXT NOT NULL UNIQUE,
                module TEXT NOT NULL DEFAULT 'TV3_OUTBOUND',
                content_hash TEXT NOT NULL,
                envelope TEXT NOT NULL,
                received_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now'))
            )"""
        )
        conn.execute(
            """CREATE TABLE IF NOT EXISTS string_packets (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                client_endpoint TEXT NOT NULL,
                module TEXT NOT NULL,
                actor_name TEXT NOT NULL,
                text_content TEXT NOT NULL,
                response_text TEXT NOT NULL,
                received_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now'))
            )"""
        )
        conn.execute(
            """CREATE TABLE IF NOT EXISTS received_files (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                client_endpoint TEXT NOT NULL,
                module TEXT NOT NULL,
                actor_name TEXT NOT NULL,
                original_name TEXT NOT NULL,
                saved_path TEXT NOT NULL,
                byte_size INTEGER NOT NULL,
                sha256 TEXT NOT NULL,
                line_count INTEGER NOT NULL DEFAULT 0,
                received_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now'))
            )"""
        )
        conn.execute(
            """CREATE TABLE IF NOT EXISTS revoked_sessions (
                session_id TEXT PRIMARY KEY,
                revoked_by TEXT NOT NULL,
                reason TEXT NOT NULL,
                revoked_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now'))
            )"""
        )
        conn.execute(
            """CREATE TABLE IF NOT EXISTS locked_users (
                username TEXT PRIMARY KEY,
                locked_by TEXT NOT NULL,
                locked_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now'))
            )"""
        )
        conn.execute(
            """CREATE TABLE IF NOT EXISTS server_flags (
                flag_key TEXT PRIMARY KEY,
                flag_value TEXT NOT NULL,
                updated_by TEXT NOT NULL,
                updated_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now'))
            )"""
        )
        conn.commit()


def recv_exact(sock: socket.socket, size: int, deadline_sec: float = FRAME_READ_DEADLINE_SEC) -> bytes | None:
    chunks: list[bytes] = []
    remaining = size
    deadline = time.monotonic() + deadline_sec
    while remaining > 0:
        if time.monotonic() > deadline:
            raise TimeoutError("Hết thời gian đọc toàn bộ gói tin (frame deadline).")
        chunk = sock.recv(min(remaining, 65536))
        if not chunk:
            if not chunks:
                return None
            raise ConnectionError("Kết nối socket bị đóng giữa chừng khi đang đọc gói tin.")
        chunks.append(chunk)
        remaining -= len(chunk)
    return b"".join(chunks)


def read_frame_header(sock: socket.socket) -> tuple[int, bytes, int] | None:
    """Đọc 17-byte CVLT header và JSON header (tối đa 256 KiB) trước khi đọc bất kỳ payload lớn nào."""
    raw_header = recv_exact(sock, HEADER_STRUCT.size)
    if raw_header is None:
        return None
    magic, pkt_type, header_len, payload_len = HEADER_STRUCT.unpack(raw_header)
    if magic != MAGIC:
        raise ValueError("Sai chữ ký giao thức CVLT Socket.")
    if pkt_type == PKT_RESPONSE:
        raise ValueError("Client không được phép gửi gói tin PKT_RESPONSE.")
    if not (1 <= header_len <= MAX_CONTROL_HEADER_BYTES):
        raise ValueError(f"Header vượt quá giới hạn an toàn ({MAX_CONTROL_HEADER_BYTES} bytes): {header_len}")
    if pkt_type != PKT_FILE_UPLOAD and payload_len != 0:
        raise ValueError("Gói tin điều khiển/chuỗi không được mang payload nhị phân.")
    if payload_len > MAX_PAYLOAD_BYTES:
        raise ValueError(f"Kích thước payload vượt quá giới hạn: {payload_len}")
    header_bytes = recv_exact(sock, header_len)
    if header_bytes is None:
        raise ConnectionError("Thiếu dữ liệu header gói tin.")
    return pkt_type, header_bytes, payload_len


def read_frame(sock: socket.socket) -> tuple[int, bytes, bytes] | None:
    raw_header = recv_exact(sock, HEADER_STRUCT.size)
    if raw_header is None:
        return None
    magic, pkt_type, header_len, payload_len = HEADER_STRUCT.unpack(raw_header)
    if magic != MAGIC:
        raise ValueError("Sai chữ ký giao thức CVLT Socket.")
    if pkt_type != PKT_FILE_UPLOAD and pkt_type != PKT_RESPONSE:
        if header_len > MAX_CONTROL_HEADER_BYTES:
            raise ValueError(f"Header vượt quá giới hạn gói điều khiển ({MAX_CONTROL_HEADER_BYTES} bytes): {header_len}")
        if payload_len != 0:
            raise ValueError("Gói tin điều khiển/chuỗi không được mang payload nhị phân.")
    if not (1 <= header_len <= MAX_HEADER_BYTES):
        raise ValueError(f"Kích thước header không hợp lệ: {header_len}")
    if payload_len > MAX_PAYLOAD_BYTES:
        raise ValueError(f"Kích thước payload vượt quá giới hạn: {payload_len}")
    header_bytes = recv_exact(sock, header_len)
    if header_bytes is None:
        raise ConnectionError("Thiếu dữ liệu header gói tin.")
    payload_bytes = b""
    if payload_len > 0:
        payload_bytes = recv_exact(sock, payload_len)
        if payload_bytes is None:
            raise ConnectionError("Thiếu dữ liệu nhị phân của gói tin.")
    return pkt_type, header_bytes, payload_bytes


def send_response(sock: socket.socket, body: dict):
    encoded = json.dumps(body, ensure_ascii=False, allow_nan=False).encode("utf-8")
    frame_header = HEADER_STRUCT.pack(MAGIC, PKT_RESPONSE, len(encoded), 0)
    sock.sendall(frame_header + encoded)


class ChronoVaultSocketServer:
    def __init__(
        self,
        host: str = "0.0.0.0",
        port: int = DEFAULT_PORT,
        database_path: str = "server/chronovault_server.sqlite3",
        files_dir: str = "server/received_files",
        token: str = DEFAULT_TOKEN,
        ui_callback=None,
    ):
        self.bind_host = host
        self.requested_port = port
        self.database_path = str(Path(database_path).resolve())
        self.files_dir = Path(files_dir).resolve()
        clean_token = str(token or "").strip()
        if not clean_token:
            raise ValueError("Mã xác thực Socket Server không được để trống.")
        self.token = clean_token
        self.ui_callback = ui_callback

        Path(self.database_path).parent.mkdir(parents=True, exist_ok=True)
        self.files_dir.mkdir(parents=True, exist_ok=True)
        init_schema(self.database_path)

        self.lan_ips = detect_lan_ips()
        self.server_socket: socket.socket | None = None
        self.bound_ip: str = host
        self.bound_port: int = port
        self.socket_fd: int = -1
        self._stop_event = threading.Event()
        self._accept_thread: threading.Thread | None = None
        self._db_lock = threading.Lock()
        self._clients_lock = threading.Lock()
        self.active_clients: dict[str, str] = {}
        self._active_sessions: dict[str, dict] = {}
        self._ep_actors: dict[str, str] = {}
        self._ip_counts: dict[str, int] = {}
        self._client_sockets: set[socket.socket] = set()
        self._client_threads: set[threading.Thread] = set()

    def primary_display_ip(self) -> str:
        if self.bound_ip not in ("0.0.0.0", "::", ""):
            return self.bound_ip
        return self.lan_ips[0] if self.lan_ips else "127.0.0.1"

    def _remember_ep_actor(self, client_ep: str | None, actor: str | None) -> str:
        clean = sanitize_log_text(str(actor or ""), 60)
        if clean in ("Client", "System", "Android Client"):
            clean = ""
        if client_ep and clean:
            with self._clients_lock:
                self._ep_actors[client_ep] = clean
            return clean
        if client_ep:
            with self._clients_lock:
                return self._ep_actors.get(client_ep, "")
        return clean

    def _emit(
        self,
        kind: str,
        message: str,
        stats: dict | None = None,
        client_ep: str | None = None,
        actor: str | None = None,
        module: str | None = None,
    ):
        ts = datetime.now().strftime("%H:%M:%S")
        line = f"[{ts}] {sanitize_log_text(message, 500)}"
        resolved_actor = self._remember_ep_actor(client_ep, actor)
        print(line, flush=True)
        cb = self.ui_callback
        if cb:
            try:
                cb(
                    {
                        "kind": kind,
                        "line": line,
                        "stats": stats,
                        "clients": self.snapshot_clients(),
                        "clientEp": client_ep,
                        "actor": resolved_actor,
                        "module": (module or "").strip().upper(),
                    }
                )
            except queue.Full:
                pass

    def snapshot_clients(self) -> list[str]:
        with self._clients_lock:
            return [f"{ep} ({info})" for ep, info in self.active_clients.items()]

    def masked_token(self) -> str:
        if len(self.token) < 12:
            return "*" * len(self.token)
        return f"{self.token[:2]}...{self.token[-2:]}"

    def query_stats_dict(self) -> dict:
        with self._db_lock, open_database(self.database_path) as conn:
            mod_rows = conn.execute("SELECT module, COUNT(*) FROM events GROUP BY module").fetchall()
            str_count = conn.execute("SELECT COUNT(*) FROM string_packets").fetchone()[0]
            file_count = conn.execute("SELECT COUNT(*) FROM received_files").fetchone()[0]
        with self._clients_lock:
            active_count = len(self.active_clients)
        by_module = {mod: cnt for mod, cnt in mod_rows}
        return {
            "totalEvents": sum(by_module.values()),
            "byModule": by_module,
            "totalStringPackets": str_count,
            "totalFiles": file_count,
            "activeClients": active_count,
            "lanIps": self.lan_ips,
            "bindSocket": f"{self.bound_ip}:{self.bound_port}",
            "socketFd": self.socket_fd,
        }

    def start(self):
        self._stop_event.clear()
        sock = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        sock.bind((self.bind_host, self.requested_port))
        sock.listen(64)
        sock.settimeout(1.0)
        self.server_socket = sock
        self.bound_ip, self.bound_port = sock.getsockname()[:2]
        self.socket_fd = sock.fileno()

        self._emit(
            "STATUS",
            f"TCP Socket Server READY | IP LAN: {', '.join(self.lan_ips)} | "
            f"Socket lắng nghe: {self.bound_ip}:{self.bound_port} (FD #{self.socket_fd})",
            self.query_stats_dict(),
        )
        self._accept_thread = threading.Thread(target=self._accept_loop, name="AcceptLoop", daemon=True)
        self._accept_thread.start()

    def stop(self):
        self._stop_event.set()
        if self.server_socket is not None:
            try:
                self.server_socket.close()
            except OSError as exc:
                if exc.errno not in (errno.EBADF, errno.ENOTCONN):
                    print(f"[WARN] Lỗi đóng server socket: {exc}", flush=True)
            self.server_socket = None
        with self._clients_lock:
            sockets_to_close = list(self._client_sockets)
            threads_to_join = list(self._client_threads)
        for cs in sockets_to_close:
            try:
                cs.shutdown(socket.SHUT_RDWR)
            except OSError as exc:
                if exc.errno not in (errno.EBADF, errno.ENOTCONN, errno.ESHUTDOWN):
                    print(f"[WARN] Lỗi shutdown client socket: {exc}", flush=True)
            try:
                cs.close()
            except OSError as exc:
                if exc.errno not in (errno.EBADF,):
                    print(f"[WARN] Lỗi đóng client socket: {exc}", flush=True)
        if self._accept_thread is not None and self._accept_thread.is_alive():
            self._accept_thread.join(timeout=2.0)
        for t in threads_to_join:
            if t.is_alive() and t is not threading.current_thread():
                t.join(timeout=2.0)
        self._emit("STATUS", "TCP Socket Server đã dừng phục vụ.")

    def _accept_loop(self):
        while not self._stop_event.is_set() and self.server_socket is not None:
            try:
                client_sock, addr = self.server_socket.accept()
            except socket.timeout:
                continue
            except OSError as exc:
                if not self._stop_event.is_set():
                    self._emit("ERROR", f"[ACCEPT] Vòng tiếp nhận kết nối dừng bất thường: {exc}")
                break
            with self._clients_lock:
                too_many = len(self.active_clients) >= MAX_CONCURRENT_CLIENTS
                ip_count = self._ip_counts.get(addr[0], 0)
                ip_limited = ip_count >= MAX_CLIENTS_PER_IP
            if too_many or ip_limited:
                limited_ep = f"{addr[0]}:{addr[1]}"
                reason = "Quá nhiều kết nối đồng thời từ cùng IP." if ip_limited else "Server đang đầy kết nối đồng thời, thử lại sau."
                self._emit("WARN", f"[LIMIT] Từ chối kết nối {limited_ep}: {reason}", client_ep=limited_ep)
                try:
                    client_sock.settimeout(1.0)
                    send_response(
                        client_sock,
                        self._base_reply(client_sock, f"{addr[0]}:{addr[1]}", "BUSY", False, reason),
                    )
                except OSError as exc:
                    print(f"[WARN] Không gửi được BUSY tới {addr[0]}:{addr[1]}: {exc}", flush=True)
                try:
                    client_sock.close()
                except OSError as exc:
                    print(f"[WARN] Lỗi đóng client bị giới hạn {addr[0]}:{addr[1]}: {exc}", flush=True)
                continue
            t = threading.Thread(
                target=self._handle_client,
                args=(client_sock, addr),
                name=f"Client-{addr[0]}:{addr[1]}",
                daemon=True,
            )
            with self._clients_lock:
                self._ip_counts[addr[0]] = self._ip_counts.get(addr[0], 0) + 1
                self._client_threads.add(t)
            t.start()

    def _authorized(self, header: dict) -> bool:
        incoming = str(header.get("token") or "")
        return bool(self.token) and hmac.compare_digest(incoming.encode("utf-8"), self.token.encode("utf-8"))

    def _base_reply(self, client_sock: socket.socket, client_ep: str, pkt_label: str, success: bool, message: str) -> dict:
        local_ip, local_port = client_sock.getsockname()[:2]
        return {
            "success": success,
            "packetType": pkt_label,
            "message": message,
            "serverIp": self.primary_display_ip() if local_ip == "0.0.0.0" else local_ip,
            "serverPort": local_port,
            "clientEndpoint": client_ep,
        }

    def _handle_client(self, client_sock: socket.socket, addr: tuple):
        client_ep = f"{addr[0]}:{addr[1]}"
        with self._clients_lock:
            self.active_clients[client_ep] = f"Socket FD #{client_sock.fileno()}"
            self._client_sockets.add(client_sock)

        auth_failures = 0
        was_authorized = False
        try:
            client_sock.settimeout(30.0)
            self._emit(
                "CONNECT",
                f"[CONNECT] Tiếp nhận kết nối từ Client {client_ep} -> Socket phục vụ {self.primary_display_ip()}:{self.bound_port}",
                client_ep=client_ep,
            )
            while not self._stop_event.is_set():
                frame_hdr = read_frame_header(client_sock)
                if frame_hdr is None:
                    break
                pkt_type, header_bytes, payload_len = frame_hdr
                try:
                    header = json.loads(header_bytes.decode("utf-8"), parse_constant=reject_json_constant)
                    if not isinstance(header, dict):
                        raise ValueError("Header gói tin phải là JSON object.")
                except (UnicodeDecodeError, json.JSONDecodeError, ValueError, RecursionError) as exc:
                    auth_failures += 1
                    self._emit(
                        "WARN",
                        f"[FRAME] {client_ep} gửi header không hợp lệ ({auth_failures}/{MAX_AUTH_FAILURES}): {sanitize_log_text(str(exc))}",
                        client_ep=client_ep,
                    )
                    send_response(client_sock, self._base_reply(client_sock, client_ep, "ERROR", False, "Lỗi giải mã định dạng gói tin."))
                    if payload_len > 0 or auth_failures >= MAX_AUTH_FAILURES:
                        break
                    continue

                if not self._authorized(header):
                    auth_failures += 1
                    self._emit(
                        "AUTH_FAIL",
                        f"[AUTH FAIL] {client_ep} gửi sai mã xác thực Socket ({auth_failures}/{MAX_AUTH_FAILURES}).",
                        client_ep=client_ep,
                    )
                    send_response(client_sock, self._base_reply(client_sock, client_ep, "AUTH_ERROR", False, "Sai mã xác thực Socket."))
                    if payload_len > 0 or auth_failures >= MAX_AUTH_FAILURES:
                        self._emit("WARN", f"[AUTH LOCK] Ngắt kết nối {client_ep} do chưa xác thực hợp lệ.", client_ep=client_ep)
                        break
                    continue

                auth_failures = 0
                was_authorized = True
                payload_bytes = b""
                if payload_len > 0:
                    payload_bytes = recv_exact(client_sock, payload_len)
                    if payload_bytes is None:
                        raise ConnectionError("Thiếu dữ liệu nhị phân của gói tin.")

                try:
                    reply = self._dispatch_packet(client_sock, client_ep, pkt_type, header, payload_bytes)
                except (sqlite3.Error, ValueError, OSError, RecursionError) as exc:
                    self._emit("ERROR", f"[DISPATCH ERROR] {client_ep}: {sanitize_log_text(str(exc))}", client_ep=client_ep)
                    client_msg = str(exc) if isinstance(exc, ValueError) else "Lỗi xử lý gói tin trên Server."
                    reply = self._base_reply(client_sock, client_ep, "ERROR", False, client_msg)
                send_response(client_sock, reply)
        except (ConnectionError, TimeoutError, socket.timeout, OSError, ValueError, sqlite3.Error, RecursionError) as exc:
            if not self._stop_event.is_set():
                self._emit("ERROR", f"[SOCKET] Kết nối {client_ep} kết thúc: {sanitize_log_text(str(exc))}", client_ep=client_ep)
        except Exception as exc:
            if not self._stop_event.is_set():
                self._emit("ERROR", f"[SOCKET UNEXPECTED] {client_ep}: {sanitize_log_text(str(exc))}", client_ep=client_ep)
        finally:
            with self._clients_lock:
                self.active_clients.pop(client_ep, None)
                self._active_sessions.pop(client_ep, None)
                self._client_sockets.discard(client_sock)
                cur = self._ip_counts.get(addr[0], 0)
                if cur <= 1:
                    self._ip_counts.pop(addr[0], None)
                else:
                    self._ip_counts[addr[0]] = cur - 1
            try:
                client_sock.close()
            except OSError as exc:
                if exc.errno not in (errno.EBADF,):
                    print(f"[WARN] Lỗi đóng socket client {client_ep}: {exc}", flush=True)
            end_stats = None
            if was_authorized:
                try:
                    end_stats = self.query_stats_dict()
                except sqlite3.Error as exc:
                    print(f"[WARN] Không đọc được thống kê khi đóng client {client_ep}: {exc}", flush=True)
            self._emit("DISCONNECT", f"[DISCONNECT] Đóng kết nối Client {client_ep}", end_stats, client_ep=client_ep)
            with self._clients_lock:
                self._ep_actors.pop(client_ep, None)
                self._client_threads.discard(threading.current_thread())

    def _check_session_revocation(self, session_id: str, username: str, role: str) -> str:
        with self._db_lock, open_database(self.database_path) as conn:
            if session_id:
                row = conn.execute(
                    "SELECT reason FROM revoked_sessions WHERE session_id = ? LIMIT 1",
                    (session_id,),
                ).fetchone()
                if row:
                    return str(row[0] or "Phiên làm việc đã bị Quản trị hệ thống thu hồi.")
            if username:
                row = conn.execute(
                    "SELECT locked_by FROM locked_users WHERE username = ? LIMIT 1",
                    (username,),
                ).fetchone()
                if row:
                    return f"Tài khoản @{username} đã bị khóa bởi {row[0]}."
            if role and role != "SYSTEM_ADMIN":
                row = conn.execute(
                    "SELECT flag_value FROM server_flags WHERE flag_key = 'maintenance_mode' LIMIT 1"
                ).fetchone()
                if row and str(row[0]).upper() == "ON":
                    return "Hệ thống đang chuyển sang Chế độ bảo trì. Chỉ Quản trị viên được giữ phiên."
        return ""

    def _dispatch_packet(
        self,
        client_sock: socket.socket,
        client_ep: str,
        pkt_type: int,
        header: dict,
        payload_bytes: bytes,
    ) -> dict:
        if pkt_type == PKT_PING:
            is_keepalive = str(header.get("command", "")).upper() == "KEEPALIVE"
            actor_label = sanitize_log_text(str(header.get("actorName", "")), 40)
            username_label = sanitize_log_text(str(header.get("username", "")), 40).lower()
            session_id = sanitize_log_text(str(header.get("sessionId", "")), 40)
            role_label = sanitize_log_text(str(header.get("role", "")), 32).upper()
            device_info = sanitize_log_text(str(header.get("deviceInfo", "")), 80)
            if is_keepalive:
                with self._clients_lock:
                    if actor_label:
                        self.active_clients[client_ep] = f"{actor_label} · FD #{client_sock.fileno()}"
                    self._active_sessions[client_ep] = {
                        "clientEndpoint": client_ep,
                        "sessionId": session_id,
                        "username": username_label,
                        "actorName": actor_label,
                        "role": role_label,
                        "deviceInfo": device_info,
                        "lastSeen": datetime.now().strftime("%H:%M:%S"),
                    }
            stats = self.query_stats_dict()
            revoked_reason = self._check_session_revocation(session_id, username_label, role_label) if is_keepalive else ""
            reply = self._base_reply(
                client_sock,
                client_ep,
                "PING",
                True,
                f"PONG từ Socket Server {self.primary_display_ip()}:{self.bound_port} (FD #{self.socket_fd})",
            )
            reply_data = dict(stats)
            if revoked_reason:
                reply_data["sessionRevoked"] = True
                reply_data["revokeReason"] = revoked_reason
                self._emit(
                    "WARN",
                    f"[ADMIN KICK] Thu hồi phiên {session_id or client_ep} (@{username_label or actor_label}): {revoked_reason}",
                    stats,
                    client_ep=client_ep,
                    actor=actor_label,
                    module="TV1_PRODUCT",
                )
            reply["data"] = reply_data
            if is_keepalive:
                if header.get("initial") is True:
                    who = f" ({actor_label})" if actor_label else ""
                    self._emit(
                        "CONNECT",
                        f"[SESSION] Client {client_ep}{who} đang giữ kết nối TCP Socket trực tuyến",
                        stats,
                        client_ep=client_ep,
                        actor=actor_label,
                    )
            else:
                self._emit(
                    "PACKET",
                    f"[PING] {client_ep} -> Trả PONG + thông số Server ({stats['totalEvents']} sự kiện, {stats['totalFiles']} file)",
                    stats,
                    client_ep=client_ep,
                    actor=actor_label,
                )
            return reply

        if pkt_type == PKT_STRING_EVENT:
            return self._process_event_packet(client_sock, client_ep, header)

        if pkt_type == PKT_STRING_COMMAND:
            return self._process_string_packet(client_sock, client_ep, header)

        if pkt_type == PKT_FILE_UPLOAD:
            return self._process_file_packet(client_sock, client_ep, header, payload_bytes)

        return self._base_reply(client_sock, client_ep, "UNKNOWN", False, f"Loại gói tin không được hỗ trợ: {pkt_type}")

    def _process_event_packet(self, client_sock: socket.socket, client_ep: str, header: dict) -> dict:
        event = header.get("event")
        if not isinstance(event, dict):
            self._emit("WARN", f"[EVENT REJECT] {client_ep}: Thiếu đối tượng event hợp lệ.", client_ep=client_ep)
            return self._base_reply(client_sock, client_ep, "EVENT", False, "Thiếu đối tượng event hợp lệ.")

        for field in ("eventId", "eventType", "aggregateId", "createdAt"):
            val = event.get(field)
            if not isinstance(val, str) or not val.strip() or len(val) > 200:
                self._emit("WARN", f"[EVENT REJECT] {client_ep}: Trường {field} không hợp lệ.", client_ep=client_ep)
                return self._base_reply(client_sock, client_ep, "EVENT", False, f"Thiếu hoặc sai trường {field}.")

        payload_obj = event.get("payload")
        if not isinstance(payload_obj, (dict, list)):
            self._emit("WARN", f"[EVENT REJECT] {client_ep}: payload phải là object hoặc array.", client_ep=client_ep)
            return self._base_reply(client_sock, client_ep, "EVENT", False, "Trường payload phải là object hoặc array.")
        if isinstance(payload_obj, dict):
            role_val = str(payload_obj.get("actorRole") or "").strip().upper()
            if role_val and role_val not in ALLOWED_ROLES:
                self._emit("WARN", f"[EVENT REJECT] {client_ep}: actorRole '{sanitize_log_text(role_val, 40)}' không hợp lệ.", client_ep=client_ep)
                return self._base_reply(client_sock, client_ep, "EVENT", False, "Vai trò người gửi sự kiện không hợp lệ.")

        module = detect_module(event)
        envelope = json.dumps(event, ensure_ascii=False, allow_nan=False, sort_keys=True, separators=(",", ":"))
        digest = hashlib.sha256(envelope.encode("utf-8")).hexdigest()

        with self._db_lock, open_database(self.database_path) as conn:
            conn.execute("BEGIN IMMEDIATE")
            previous = conn.execute(
                "SELECT sequence, content_hash FROM events WHERE event_id = ?",
                (event["eventId"],),
            ).fetchone()
            if previous:
                if previous[1] != digest:
                    conn.rollback()
                    self._emit("WARN", f"[EVENT CONFLICT] {client_ep}: eventId={sanitize_log_text(event['eventId'], 64)} trùng nhưng khác dữ liệu.", client_ep=client_ep)
                    return self._base_reply(client_sock, client_ep, "EVENT", False, "eventId bị trùng nhưng khác dữ liệu.")
                sequence, duplicate = previous[0], True
            else:
                cursor = conn.execute(
                    "INSERT INTO events(event_id, module, content_hash, envelope) VALUES (?, ?, ?, ?)",
                    (event["eventId"], module, digest, envelope),
                )
                sequence, duplicate = cursor.lastrowid, False
            conn.commit()

        stats = self.query_stats_dict()
        status_label = "TRÙNG LẶP (ACK)" if duplicate else "MỚI (Đã lưu SQLite)"
        safe_type = sanitize_log_text(event["eventType"], 80)
        safe_agg = sanitize_log_text(event["aggregateId"], 80)
        safe_actor = sanitize_log_text(extract_actor(event), 80)
        safe_summary = sanitize_log_text(extract_summary(event), 160)
        is_client_err = False
        sev = ""
        if isinstance(payload_obj, dict):
            is_client_err = bool(payload_obj.get("clientError"))
            sev = str(payload_obj.get("severity") or "").strip().upper()
        upper_type = safe_type.upper()
        if not is_client_err and any(upper_type.endswith(sfx) for sfx in ("_FAILED", "_ERROR", "_DENIED", "_REJECTED", "_INVALID", "_DISCREPANCY")):
            is_client_err = True
        if is_client_err or sev in ("WARN", "ERROR"):
            emit_kind = "ERROR" if sev == "ERROR" else "WARN"
            tag_prefix = "[CLIENT ERROR]" if emit_kind == "ERROR" else "[CLIENT WARN]"
        else:
            emit_kind = "EVENT"
            tag_prefix = "[EVENT]"
        self._emit(
            emit_kind,
            f"{tag_prefix} {client_ep} -> [{module}] #{sequence} {safe_type} ({safe_agg}) "
            f"| {safe_actor}: {safe_summary} [{status_label}]",
            stats,
            client_ep=client_ep,
            actor=safe_actor,
            module=module,
        )
        reply = self._base_reply(
            client_sock,
            client_ep,
            "EVENT_ACK",
            True,
            f"Server đã xử lý sự kiện #{sequence} [{module}] ({status_label})",
        )
        reply["eventId"] = event["eventId"]
        reply["sequence"] = sequence
        reply["duplicate"] = duplicate
        reply["data"] = {"module": module, "sha256": digest}
        return reply

    def _process_string_packet(self, client_sock: socket.socket, client_ep: str, header: dict) -> dict:
        raw_text = str(header.get("text") or "").strip()
        module = sanitize_log_text(str(header.get("module") or "GENERAL"), 40) or "GENERAL"
        actor = sanitize_log_text(str(header.get("actorName") or "Client"), 80) or "Client"
        if not raw_text:
            self._emit("WARN", f"[STRING REJECT] {client_ep}: Chuỗi gửi lên rỗng.", client_ep=client_ep)
            return self._base_reply(client_sock, client_ep, "STRING", False, "Chuỗi gửi lên không được rỗng.")

        upper = raw_text.upper()
        if upper == "STATS":
            stats = self.query_stats_dict()
            processed_text = (
                f"Thống kê Server {self.primary_display_ip()}:{self.bound_port}: "
                f"{stats['totalEvents']} sự kiện, {stats['totalStringPackets']} gói chuỗi, "
                f"{stats['totalFiles']} file đã nhận."
            )
            data = stats
        elif upper == "LIST_FILES":
            with self._db_lock, open_database(self.database_path) as conn:
                rows = conn.execute(
                    "SELECT original_name, byte_size, sha256, received_at FROM received_files ORDER BY id DESC LIMIT 10"
                ).fetchall()
            files_info = [
                {"fileName": r[0], "byteSize": r[1], "sha256": r[2][:12], "receivedAt": r[3]} for r in rows
            ]
            processed_text = f"Server đang lưu {len(files_info)} file gần nhất."
            data = {"files": files_info}
        elif upper == "ADMIN_LIST_SESSIONS":
            with self._clients_lock:
                sessions = list(self._active_sessions.values())
            processed_text = f"Đang có {len(sessions)} phiên trực tuyến trên Socket Server."
            data = {"sessions": sessions}
        elif upper.startswith("ADMIN_REVOKE_SESSION "):
            target_sid = sanitize_log_text(raw_text.split(" ", 1)[1].strip(), 64)
            if not target_sid:
                return self._base_reply(client_sock, client_ep, "STRING", False, "Thiếu mã phiên cần thu hồi.")
            with self._db_lock, open_database(self.database_path) as conn:
                conn.execute(
                    "INSERT OR REPLACE INTO revoked_sessions(session_id, revoked_by, reason) VALUES (?, ?, ?)",
                    (target_sid, actor, f"Quản trị viên {actor} đã thu hồi phiên từ xa."),
                )
                conn.commit()
            processed_text = f"Đã ghi nhận thu hồi phiên {target_sid} trên Server."
            data = {"revokedSessionId": target_sid}
        elif upper.startswith("ADMIN_REVOKE_ALL_EXCEPT "):
            keep_sid = sanitize_log_text(raw_text.split(" ", 1)[1].strip(), 64)
            with self._clients_lock:
                other_sids = [
                    s.get("sessionId", "")
                    for s in self._active_sessions.values()
                    if s.get("sessionId") and s.get("sessionId") != keep_sid
                ]
            with self._db_lock, open_database(self.database_path) as conn:
                for sid in other_sids:
                    conn.execute(
                        "INSERT OR REPLACE INTO revoked_sessions(session_id, revoked_by, reason) VALUES (?, ?, ?)",
                        (sid, actor, f"Quản trị viên {actor} đã thu hồi hàng loạt các phiên đang mở."),
                    )
                conn.commit()
            processed_text = f"Đã đánh dấu thu hồi {len(other_sids)} phiên trực tuyến khác."
            data = {"revokedCount": len(other_sids)}
        elif upper.startswith("ADMIN_LOCK_USER "):
            target_user = sanitize_log_text(raw_text.split(" ", 1)[1].strip(), 64).lower()
            with self._db_lock, open_database(self.database_path) as conn:
                conn.execute(
                    "INSERT OR REPLACE INTO locked_users(username, locked_by) VALUES (?, ?)",
                    (target_user, actor),
                )
                conn.commit()
            processed_text = f"Đã khóa tài khoản @{target_user} trên Socket Server."
            data = {"lockedUsername": target_user}
        elif upper.startswith("ADMIN_UNLOCK_USER "):
            target_user = sanitize_log_text(raw_text.split(" ", 1)[1].strip(), 64).lower()
            with self._db_lock, open_database(self.database_path) as conn:
                conn.execute("DELETE FROM locked_users WHERE username = ?", (target_user,))
                conn.commit()
            processed_text = f"Đã mở khóa tài khoản @{target_user} trên Socket Server."
            data = {"unlockedUsername": target_user}
        elif upper.startswith("ADMIN_MAINTENANCE "):
            flag = raw_text.split(" ", 1)[1].strip().upper()
            flag_val = "ON" if flag == "ON" else "OFF"
            with self._db_lock, open_database(self.database_path) as conn:
                conn.execute(
                    "INSERT OR REPLACE INTO server_flags(flag_key, flag_value, updated_by) VALUES ('maintenance_mode', ?, ?)",
                    (flag_val, actor),
                )
                conn.commit()
            processed_text = f"Đã đặt Chế độ bảo trì trên Server = {flag_val}."
            data = {"maintenanceMode": flag_val}
        else:
            words = len(raw_text.split())
            digest = hashlib.sha256(raw_text.encode("utf-8")).hexdigest()[:16]
            safe_upper = sanitize_log_text(raw_text.upper(), 160)
            processed_text = (
                f"Server đã nhận và xử lý chuỗi ({len(raw_text)} ký tự, {words} từ): "
                f"\"{safe_upper}\" [SHA256={digest}...]"
            )
            data = {
                "original": raw_text,
                "normalized": raw_text.upper(),
                "charCount": len(raw_text),
                "wordCount": words,
                "sha256Prefix": digest,
            }

        with self._db_lock, open_database(self.database_path) as conn:
            conn.execute(
                "INSERT INTO string_packets(client_endpoint, module, actor_name, text_content, response_text) VALUES (?, ?, ?, ?, ?)",
                (client_ep, module, actor, raw_text, processed_text),
            )
            conn.commit()

        stats = self.query_stats_dict()
        self._emit(
            "STRING",
            f"[STRING] {client_ep} ({actor}/{module}) gửi: \"{sanitize_log_text(raw_text, 160)}\" -> Trả kết quả: {sanitize_log_text(processed_text, 200)}",
            stats,
            client_ep=client_ep,
            actor=actor,
            module=module,
        )
        reply = self._base_reply(client_sock, client_ep, "STRING_RESULT", True, processed_text)
        reply["data"] = data
        return reply

    def _process_file_packet(
        self,
        client_sock: socket.socket,
        client_ep: str,
        header: dict,
        payload_bytes: bytes,
    ) -> dict:
        raw_name = str(header.get("fileName") or "").strip()
        basename = raw_name.replace("\\", "/").split("/")[-1].strip()
        if re.search(r"[\x00-\x1f\x7f-\x9f]", basename):
            self._emit("WARN", f"[FILE REJECT] {client_ep}: Tên file chứa ký tự điều khiển.", client_ep=client_ep)
            return self._base_reply(client_sock, client_ep, "FILE", False, "Tên file chứa ký tự điều khiển không hợp lệ.")
        safe_name = basename
        ext = Path(safe_name).suffix.lower()
        if (
            not safe_name
            or safe_name in (".", "..")
            or ":" in safe_name
            or not SAFE_FILENAME_RE.match(safe_name)
            or ext not in ALLOWED_FILE_EXTENSIONS
        ):
            self._emit("WARN", f"[FILE REJECT] {client_ep}: Tên hoặc định dạng file không hợp lệ ({sanitize_log_text(safe_name, 60)}).", client_ep=client_ep)
            return self._base_reply(
                client_sock,
                client_ep,
                "FILE",
                False,
                "Tên hoặc định dạng file không hợp lệ (chỉ chấp nhận .csv, .txt, .json, .log).",
            )

        if not payload_bytes:
            self._emit("WARN", f"[FILE REJECT] {client_ep}: File {safe_name} rỗng (0 bytes).", client_ep=client_ep)
            return self._base_reply(client_sock, client_ep, "FILE", False, "Không chấp nhận tệp rỗng (0 bytes).")

        declared_size = header.get("fileSize")
        if declared_size is not None and declared_size != len(payload_bytes):
            self._emit("WARN", f"[FILE REJECT] {client_ep}: Kích thước khai báo {declared_size} != thực tế {len(payload_bytes)}.", client_ep=client_ep)
            return self._base_reply(client_sock, client_ep, "FILE", False, "Kích thước tệp khai báo không khớp dữ liệu truyền.")

        module = sanitize_log_text(str(header.get("module") or "GENERAL"), 40) or "GENERAL"
        actor = sanitize_log_text(str(header.get("actorName") or "Client"), 80) or "Client"
        expected_sha = str(header.get("sha256") or "").strip().lower()
        if not SHA256_RE.match(expected_sha):
            self._emit("WARN", f"[FILE REJECT] {client_ep}: Thiếu mã băm SHA-256 hợp lệ cho {safe_name}.", client_ep=client_ep)
            return self._base_reply(client_sock, client_ep, "FILE", False, "Thiếu mã băm SHA-256 hợp lệ (64 ký tự hex).")
        actual_sha = hashlib.sha256(payload_bytes).hexdigest()

        if expected_sha != actual_sha:
            self._emit("ERROR", f"[FILE ERROR] {client_ep} gửi {safe_name} nhưng sai checksum SHA-256!", client_ep=client_ep)
            return self._base_reply(client_sock, client_ep, "FILE", False, "File bị lỗi toàn vẹn (SHA-256 không khớp).")

        try:
            text_preview = payload_bytes.decode("utf-8")
        except UnicodeDecodeError:
            self._emit("WARN", f"[FILE REJECT] {client_ep}: Nội dung {safe_name} không phải UTF-8 hợp lệ.", client_ep=client_ep)
            return self._base_reply(client_sock, client_ep, "FILE", False, "Nội dung tệp văn bản phải là UTF-8 hợp lệ.")

        if ext == ".json":
            try:
                json.loads(text_preview, parse_constant=reject_json_constant)
            except (json.JSONDecodeError, ValueError, RecursionError):
                self._emit("WARN", f"[FILE REJECT] {client_ep}: Nội dung JSON của {safe_name} không hợp lệ.", client_ep=client_ep)
                return self._base_reply(client_sock, client_ep, "FILE", False, "Nội dung tệp .json không đúng cú pháp.")

        line_count = len(text_preview.splitlines())
        current_used = sum(p.stat().st_size for p in self.files_dir.iterdir() if p.is_file())
        if current_used + len(payload_bytes) > MAX_TOTAL_UPLOAD_BYTES:
            self._emit("WARN", f"[DISK QUOTA] Từ chối lưu {safe_name}: vượt ngưỡng dung lượng lưu trữ Server.", client_ep=client_ep)
            return self._base_reply(client_sock, client_ep, "FILE", False, "Dung lượng lưu trữ file trên Server đã đầy.")

        stamp = datetime.now().strftime("%Y%m%d_%H%M%S_%f")
        unique_sfx = os.urandom(3).hex()
        saved_name = f"{stamp}_{unique_sfx}_{safe_name}"
        saved_path = (self.files_dir / saved_name).resolve()
        if not saved_path.is_relative_to(self.files_dir):
            return self._base_reply(client_sock, client_ep, "FILE", False, "Đường dẫn lưu trữ không hợp lệ.")

        with open(saved_path, "xb") as out_file:
            out_file.write(payload_bytes)
        try:
            with self._db_lock, open_database(self.database_path) as conn:
                conn.execute(
                    """INSERT INTO received_files
                       (client_endpoint, module, actor_name, original_name, saved_path, byte_size, sha256, line_count)
                       VALUES (?, ?, ?, ?, ?, ?, ?, ?)""",
                    (client_ep, module, actor, safe_name, str(saved_path), len(payload_bytes), actual_sha, line_count),
                )
                conn.commit()
        except Exception:
            try:
                saved_path.unlink(missing_ok=True)
            except OSError as exc:
                print(f"[WARN] Không xóa được file dở {saved_path}: {exc}", flush=True)
            raise

        stats = self.query_stats_dict()
        summary_msg = (
            f"Server đã nhận file '{safe_name}' ({len(payload_bytes)} bytes, {line_count} dòng, "
            f"SHA256={actual_sha[:12]}...) và lưu tại {saved_name}"
        )
        self._emit(
            "FILE",
            f"[FILE] {client_ep} ({actor}/{module}) -> {summary_msg}",
            stats,
            client_ep=client_ep,
            actor=actor,
            module=module,
        )

        reply = self._base_reply(client_sock, client_ep, "FILE_RESULT", True, summary_msg)
        reply["data"] = {
            "originalName": safe_name,
            "savedName": saved_name,
            "byteSize": len(payload_bytes),
            "lineCount": line_count,
            "sha256": actual_sha,
        }
        return reply


def run_gui(server: ChronoVaultSocketServer):
    import tkinter as tk
    from tkinter import ttk

    root = tk.Tk()
    ui_queue: queue.Queue = queue.Queue(maxsize=2000)
    server.ui_callback = ui_queue.put
    try:
        server.start()
    except Exception:
        server.ui_callback = None
        root.destroy()
        raise
    root.title("ChronoVault WMS — Standalone TCP Socket Server")
    root.geometry("1260x720")
    root.configure(bg="#0F172A")

    style = ttk.Style(root)
    try:
        style.theme_use("clam")
    except tk.TclError:
        pass
    style.configure(
        "CVLT.Treeview",
        background="#0B1220",
        foreground="#E2E8F0",
        fieldbackground="#0B1220",
        rowheight=26,
        font=("Consolas", 9),
        borderwidth=0,
    )
    style.configure(
        "CVLT.Treeview.Heading",
        background="#1E293B",
        foreground="#D4AF37",
        font=("Segoe UI", 9, "bold"),
        relief="flat",
        padding=(6, 6),
    )
    style.map(
        "CVLT.Treeview",
        background=[("selected", "#1D4ED8")],
        foreground=[("selected", "#FFFFFF")],
    )
    style.map("CVLT.Treeview.Heading", background=[("active", "#334155")])

    header = tk.Frame(root, bg="#1E293B", padx=16, pady=12)
    header.pack(fill=tk.X)

    tk.Label(
        header,
        text="CHRONOVAULT WMS — STANDALONE TCP SOCKET SERVER (KHÔNG HTTP / API)",
        fg="#D4AF37",
        bg="#1E293B",
        font=("Segoe UI", 12, "bold"),
    ).pack(anchor="w")

    info_text = (
        f"IP LAN máy chủ: {', '.join(server.lan_ips)}   |   "
        f"Socket phục vụ: {server.bound_ip}:{server.bound_port} (FD #{server.socket_fd})   |   "
        f"Emulator IP: 10.0.2.2:{server.bound_port}   |   Token: {server.masked_token()}"
    )
    tk.Label(
        header,
        text=info_text,
        fg="#F8FAFC",
        bg="#1E293B",
        font=("Consolas", 10),
    ).pack(anchor="w", pady=(6, 0))

    stats_var = tk.StringVar(value="Đang lắng nghe kết nối...")
    tk.Label(
        root,
        textvariable=stats_var,
        fg="#34D399",
        bg="#0F172A",
        font=("Segoe UI", 10, "bold"),
        padx=16,
        pady=8,
    ).pack(anchor="w")

    body = tk.PanedWindow(root, orient=tk.HORIZONTAL, bg="#0F172A", sashwidth=6)
    body.pack(fill=tk.BOTH, expand=True, padx=16, pady=(0, 12))

    left_frame = tk.Frame(body, bg="#1E293B")
    left_title_var = tk.StringVar(value="Lọc theo tài khoản (Gom phiên)")
    tk.Label(
        left_frame,
        textvariable=left_title_var,
        fg="#E2E8F0",
        bg="#1E293B",
        font=("Segoe UI", 10, "bold"),
        pady=6,
    ).pack(anchor="w", padx=8)

    mode_bar = tk.Frame(left_frame, bg="#1E293B")
    mode_bar.pack(fill=tk.X, padx=8, pady=(0, 6))
    btn_mode_actor = tk.Button(
        mode_bar,
        text="Theo tài khoản",
        bg="#2563EB",
        fg="#FFFFFF",
        relief=tk.FLAT,
        font=("Segoe UI", 8, "bold"),
        padx=8,
        pady=3,
    )
    btn_mode_actor.pack(side=tk.LEFT, fill=tk.X, expand=True, padx=(0, 4))
    btn_mode_socket = tk.Button(
        mode_bar,
        text="Theo Socket",
        bg="#334155",
        fg="#CBD5E1",
        relief=tk.FLAT,
        font=("Segoe UI", 8, "bold"),
        padx=8,
        pady=3,
    )
    btn_mode_socket.pack(side=tk.LEFT, fill=tk.X, expand=True)

    clients_list = tk.Listbox(
        left_frame,
        bg="#0B1220",
        fg="#93C5FD",
        selectbackground="#1D4ED8",
        selectforeground="#FFFFFF",
        font=("Consolas", 9),
        width=36,
        exportselection=False,
    )
    clients_list.pack(fill=tk.BOTH, expand=True, padx=8, pady=(0, 8))
    body.add(left_frame)

    right_frame = tk.Frame(body, bg="#1E293B")
    right_hdr = tk.Frame(right_frame, bg="#1E293B")
    right_hdr.pack(fill=tk.X, padx=8, pady=(6, 4))
    log_title_var = tk.StringVar(value="Nhật ký tổng hợp (Tất cả)")
    tk.Label(
        right_hdr,
        textvariable=log_title_var,
        fg="#E2E8F0",
        bg="#1E293B",
        font=("Segoe UI", 10, "bold"),
    ).pack(side=tk.LEFT)
    btn_show_all = tk.Button(
        right_hdr,
        text="Xóa bộ lọc",
        bg="#334155",
        fg="#F8FAFC",
        relief=tk.FLAT,
        font=("Segoe UI", 8, "bold"),
        padx=10,
        pady=2,
    )
    btn_show_all.pack(side=tk.RIGHT)

    filter_bar = tk.Frame(right_frame, bg="#1E293B")
    filter_bar.pack(fill=tk.X, padx=8, pady=(0, 6))
    tk.Label(
        filter_bar,
        text="Tìm nhanh:",
        fg="#CBD5E1",
        bg="#1E293B",
        font=("Segoe UI", 9),
    ).pack(side=tk.LEFT, padx=(0, 6))

    search_var = tk.StringVar(value="")
    search_entry = tk.Entry(
        filter_bar,
        textvariable=search_var,
        bg="#0B1220",
        fg="#F8FAFC",
        insertbackground="#F8FAFC",
        relief=tk.FLAT,
        font=("Consolas", 9),
    )
    search_entry.pack(side=tk.LEFT, fill=tk.X, expand=True, ipady=4, padx=(0, 8))

    FILTER_OPTIONS = [
        "Tất cả loại",
        "TV1_PRODUCT",
        "TV2_INBOUND",
        "TV3_OUTBOUND",
        "TV4_INVENTORY",
        "TV5_DASHBOARD",
        "FILE (Tệp)",
        "STRING (Chuỗi)",
        "SESSION / PING",
        "Cảnh báo / Lỗi",
    ]
    type_filter_var = tk.StringVar(value=FILTER_OPTIONS[0])
    type_menu = tk.OptionMenu(filter_bar, type_filter_var, *FILTER_OPTIONS)
    type_menu.configure(
        bg="#334155",
        fg="#F8FAFC",
        activebackground="#475569",
        activeforeground="#FFFFFF",
        highlightthickness=0,
        relief=tk.FLAT,
        font=("Segoe UI", 8, "bold"),
    )
    type_menu["menu"].configure(bg="#1E293B", fg="#F8FAFC", font=("Segoe UI", 9))
    type_menu.pack(side=tk.RIGHT)

    table_wrap = tk.Frame(right_frame, bg="#0B1220")
    table_wrap.pack(fill=tk.BOTH, expand=True, padx=8, pady=(0, 6))

    columns = ("time", "level", "module", "client", "actor", "detail")
    log_tree = ttk.Treeview(
        table_wrap,
        columns=columns,
        show="headings",
        style="CVLT.Treeview",
        selectmode="browse",
    )
    col_specs = [
        ("time", "Thời gian", 76, False, tk.CENTER),
        ("level", "Loại", 112, False, tk.CENTER),
        ("module", "Phân hệ", 116, False, tk.CENTER),
        ("client", "Client / Socket", 132, False, tk.W),
        ("actor", "Tài khoản", 155, False, tk.W),
        ("detail", "Nội dung chi tiết", 420, True, tk.W),
    ]
    for col_id, col_title, col_width, col_stretch, col_anchor in col_specs:
        log_tree.heading(col_id, text=col_title, anchor=col_anchor)
        log_tree.column(col_id, width=col_width, minwidth=64, stretch=col_stretch, anchor=col_anchor)

    log_tree.tag_configure("warn", foreground="#FBBF24", background="#231D0F")
    log_tree.tag_configure("error", foreground="#F87171", background="#291316")
    log_tree.tag_configure("file", foreground="#38BDF8", background="#0B1829")
    log_tree.tag_configure("session", foreground="#34D399", background="#0C201B")
    log_tree.tag_configure("disconnect", foreground="#94A3B8", background="#0B1220")
    log_tree.tag_configure("even", foreground="#E2E8F0", background="#0B1220")
    log_tree.tag_configure("odd", foreground="#E2E8F0", background="#0F172A")

    vsb = ttk.Scrollbar(table_wrap, orient=tk.VERTICAL, command=log_tree.yview)
    hsb = ttk.Scrollbar(table_wrap, orient=tk.HORIZONTAL, command=log_tree.xview)
    log_tree.configure(yscrollcommand=vsb.set, xscrollcommand=hsb.set)
    log_tree.grid(row=0, column=0, sticky="nsew")
    vsb.grid(row=0, column=1, sticky="ns")
    hsb.grid(row=1, column=0, sticky="ew")
    table_wrap.rowconfigure(0, weight=1)
    table_wrap.columnconfigure(0, weight=1)

    detail_var = tk.StringVar(value="Nhấn vào bất kỳ hàng nào trong bảng để xem trọn vẹn nội dung chi tiết.")
    detail_bar = tk.Label(
        right_frame,
        textvariable=detail_var,
        bg="#0F172A",
        fg="#CBD5E1",
        font=("Consolas", 9),
        anchor="w",
        justify=tk.LEFT,
        padx=10,
        pady=6,
        wraplength=860,
    )
    detail_bar.pack(fill=tk.X, padx=8, pady=(0, 8))
    body.add(right_frame)

    ANONYMOUS_ACTOR = "Chưa định danh"
    records: deque[dict] = deque(maxlen=4000)
    ep_to_actor: dict[str, str] = {}
    ep_order: deque[str] = deque()
    actor_last_seq: dict[str, int] = {}
    row_keys: list[str | None] = [None]
    latest_active_clients: list[str] = []
    group_mode = "actor"  # "actor" | "socket"
    selected_key: str | None = None
    seq_counter = 0

    def active_ep_actor_map() -> dict[str, str]:
        mapping: dict[str, str] = {}
        for item in latest_active_clients:
            ep, _, rest = item.partition(" ")
            actor_name = ""
            if rest.startswith("(") and rest.endswith(")"):
                inner = rest[1:-1]
                if " · FD #" in inner:
                    actor_name = inner.split(" · FD #", 1)[0].strip()
            mapping[ep] = actor_name or ep_to_actor.get(ep, "")
        return mapping

    def matches_filter(rec: dict) -> bool:
        if selected_key is not None:
            if group_mode == "actor":
                rec_actor = rec["actor"] or (ANONYMOUS_ACTOR if rec["clientEp"] else "")
                if rec_actor != selected_key:
                    return False
            else:
                if rec["clientEp"] != selected_key:
                    return False

        tf = type_filter_var.get()
        if tf != FILTER_OPTIONS[0]:
            if tf.startswith("TV"):
                if rec["module"] != tf:
                    return False
            elif tf.startswith("FILE"):
                if rec["kind"] != "FILE":
                    return False
            elif tf.startswith("STRING"):
                if rec["kind"] != "STRING":
                    return False
            elif tf.startswith("SESSION"):
                if rec["kind"] not in ("CONNECT", "DISCONNECT", "PACKET"):
                    return False
            elif tf.startswith("Cảnh báo"):
                if rec["kind"] not in ("WARN", "ERROR", "AUTH_FAIL"):
                    return False

        q = search_var.get().strip().lower()
        if q:
            haystack = f"{rec['line']} {rec['actor']} {rec['module']} {rec['clientEp'] or ''}".lower()
            if q not in haystack:
                return False
        return True

    def update_log_title(shown_count: int | None = None):
        count = shown_count if shown_count is not None else sum(1 for r in records if matches_filter(r))
        tf = type_filter_var.get()
        q = search_var.get().strip()
        suffix_parts = []
        if tf != FILTER_OPTIONS[0]:
            suffix_parts.append(tf)
        if q:
            suffix_parts.append(f'tìm "{q}"')
        suffix_parts.append(f"{count} dòng")
        suffix = " · ".join(suffix_parts)
        if selected_key is None:
            log_title_var.set(f"Nhật ký tổng hợp ({suffix})")
        elif group_mode == "actor":
            online_actors = {a for a in active_ep_actor_map().values() if a}
            st = "Đang online" if selected_key in online_actors else "Đã thoát"
            log_title_var.set(f"Tài khoản: {selected_key} ({st} · {suffix})")
        else:
            active_map = active_ep_actor_map()
            st = "Đang kết nối" if selected_key in active_map else "Đã đóng"
            who = active_map.get(selected_key) or ep_to_actor.get(selected_key) or ""
            label = f"{selected_key} · {who}" if who else selected_key
            log_title_var.set(f"Socket {label} ({st} · {suffix})")

    def kind_to_tag(kind: str, row_index: int = 0) -> str:
        if kind in ("ERROR", "AUTH_FAIL"):
            return "error"
        if kind == "WARN":
            return "warn"
        if kind == "FILE":
            return "file"
        if kind == "CONNECT":
            return "session"
        if kind == "DISCONNECT":
            return "disconnect"
        return "even" if row_index % 2 == 0 else "odd"

    def parse_row_cells(rec: dict) -> tuple[str, str, str, str, str, str]:
        raw = rec["line"]
        time_str = "--:--:--"
        rest = raw
        m_ts = re.match(r"^\[(\d{2}:\d{2}:\d{2})\]\s*(.*)$", raw)
        if m_ts:
            time_str, rest = m_ts.group(1), m_ts.group(2)

        level_str = rec.get("kind") or "STATUS"
        m_tag = re.match(r"^\[([^\]]+)\]\s*(.*)$", rest)
        if m_tag:
            level_str, rest = m_tag.group(1), m_tag.group(2)

        ep = rec.get("clientEp") or ""
        if ep and rest.startswith(ep):
            rest = rest[len(ep):].lstrip(" :->")
        mod = rec.get("module") or ""
        if mod and rest.startswith(f"[{mod}]"):
            rest = rest[len(mod) + 2:].strip()

        display_mod = mod or ("SOCKET" if ep else "SYSTEM")
        display_ep = ep or "Server"
        display_actor = rec.get("actor") or ("—" if not ep else ANONYMOUS_ACTOR)
        return (time_str, level_str, display_mod, display_ep, display_actor, rest)

    row_item_to_full: dict[str, str] = {}

    def on_tree_select(_event=None):
        sel = log_tree.selection()
        if not sel:
            return
        full_text = row_item_to_full.get(sel[0], "")
        if full_text:
            detail_var.set(full_text)

    log_tree.bind("<<TreeviewSelect>>", on_tree_select)

    def append_log_row(rec: dict):
        children = log_tree.get_children()
        tag = kind_to_tag(rec["kind"], len(children))
        iid = log_tree.insert("", tk.END, values=parse_row_cells(rec), tags=(tag,))
        row_item_to_full[iid] = rec["line"]
        if len(children) >= 4000:
            for old_id in children[:400]:
                log_tree.delete(old_id)
                row_item_to_full.pop(old_id, None)
        log_tree.see(iid)

    def render_filtered_logs():
        matched = [r for r in records if matches_filter(r)]
        log_tree.delete(*log_tree.get_children())
        row_item_to_full.clear()
        last_iid = None
        for idx, rec in enumerate(matched):
            tag = kind_to_tag(rec["kind"], idx)
            last_iid = log_tree.insert("", tk.END, values=parse_row_cells(rec), tags=(tag,))
            row_item_to_full[last_iid] = rec["line"]
        if last_iid is not None:
            log_tree.see(last_iid)
        update_log_title(len(matched))

    def rebuild_left_listbox():
        active_map = active_ep_actor_map()
        clients_list.delete(0, tk.END)
        row_keys.clear()

        if group_mode == "actor":
            left_title_var.set("Theo tài khoản (Gom mọi phiên)")
            clients_list.insert(tk.END, f"[Tất cả tài khoản] ({len(records)} dòng)")
            clients_list.itemconfig(0, fg="#F8FAFC")
            row_keys.append(None)

            counts: dict[str, int] = {}
            for r in records:
                if r["clientEp"] or r["actor"]:
                    key = r["actor"] or ANONYMOUS_ACTOR
                    counts[key] = counts.get(key, 0) + 1

            online_actors = {a for a in active_map.values() if a}
            all_actors = set(counts.keys()) | online_actors
            ordered_actors = sorted(
                all_actors,
                key=lambda a: (0 if a in online_actors else 1, -actor_last_seq.get(a, 0), a.lower()),
            )
            for actor_name in ordered_actors:
                is_on = actor_name in online_actors
                dot = "●" if is_on else "○"
                cnt = counts.get(actor_name, 0)
                idx = clients_list.size()
                clients_list.insert(tk.END, f"{dot} {actor_name} ({cnt} dòng)")
                clients_list.itemconfig(idx, fg="#34D399" if is_on else "#94A3B8")
                row_keys.append(actor_name)
        else:
            left_title_var.set("Theo phiên Socket (IP:Port)")
            clients_list.insert(tk.END, f"[Tất cả Socket] ({len(records)} dòng)")
            clients_list.itemconfig(0, fg="#F8FAFC")
            row_keys.append(None)

            ep_counts: dict[str, int] = {}
            for r in records:
                if r["clientEp"]:
                    ep_counts[r["clientEp"]] = ep_counts.get(r["clientEp"], 0) + 1

            for item in latest_active_clients:
                ep = item.split(" ", 1)[0]
                idx = clients_list.size()
                clients_list.insert(tk.END, f"● {item}")
                clients_list.itemconfig(idx, fg="#34D399")
                row_keys.append(ep)

            for ep in reversed(ep_order):
                if ep not in active_map and ep in ep_counts:
                    who = ep_to_actor.get(ep, "")
                    who_part = f" · {who}" if who else ""
                    idx = clients_list.size()
                    clients_list.insert(tk.END, f"○ {ep}{who_part} ({ep_counts[ep]})")
                    clients_list.itemconfig(idx, fg="#94A3B8")
                    row_keys.append(ep)

        target_idx = 0
        if selected_key is not None and selected_key in row_keys:
            target_idx = row_keys.index(selected_key)
        clients_list.selection_clear(0, tk.END)
        clients_list.selection_set(target_idx)
        clients_list.activate(target_idx)
        update_log_title()

    def set_group_mode(new_mode: str):
        nonlocal group_mode, selected_key
        if group_mode == new_mode:
            return
        group_mode = new_mode
        selected_key = None
        if group_mode == "actor":
            btn_mode_actor.configure(bg="#2563EB", fg="#FFFFFF")
            btn_mode_socket.configure(bg="#334155", fg="#CBD5E1")
        else:
            btn_mode_actor.configure(bg="#334155", fg="#CBD5E1")
            btn_mode_socket.configure(bg="#2563EB", fg="#FFFFFF")
        rebuild_left_listbox()
        render_filtered_logs()

    def select_key(new_key: str | None):
        nonlocal selected_key
        if selected_key == new_key:
            return
        selected_key = new_key
        render_filtered_logs()
        rebuild_left_listbox()

    def on_list_select(_event=None):
        sel = clients_list.curselection()
        if not sel:
            return
        idx = sel[0]
        if 0 <= idx < len(row_keys):
            select_key(row_keys[idx])

    def reset_all_filters():
        nonlocal selected_key
        selected_key = None
        search_var.set("")
        type_filter_var.set(FILTER_OPTIONS[0])
        rebuild_left_listbox()
        render_filtered_logs()

    btn_mode_actor.configure(command=lambda: set_group_mode("actor"))
    btn_mode_socket.configure(command=lambda: set_group_mode("socket"))
    clients_list.bind("<<ListboxSelect>>", on_list_select)
    btn_show_all.configure(command=reset_all_filters)
    search_var.trace_add("write", lambda *_a: render_filtered_logs())
    type_filter_var.trace_add("write", lambda *_a: render_filtered_logs())

    def refresh_stats(stats: dict | None, clients: list[str] | None):
        nonlocal latest_active_clients
        if stats:
            stats_var.set(
                f"Client đang kết nối: {stats['activeClients']}   |   "
                f"Sự kiện đã xử lý: {stats['totalEvents']}   |   "
                f"Gói tin chuỗi: {stats['totalStringPackets']}   |   "
                f"File đã nhận: {stats['totalFiles']}   |   "
                f"Thư mục file: {server.files_dir}"
            )
        if clients is not None:
            latest_active_clients = list(clients)
            rebuild_left_listbox()

    def record_log(item: dict) -> bool:
        nonlocal seq_counter
        seq_counter += 1
        ep = item.get("clientEp")
        actor = (item.get("actor") or "").strip()
        if ep:
            if ep not in ep_to_actor:
                ep_order.append(ep)
                if len(ep_order) > 200:
                    old_ep = ep_order.popleft()
                    ep_to_actor.pop(old_ep, None)
            if actor:
                ep_to_actor[ep] = actor
            else:
                actor = ep_to_actor.get(ep, "")

        backfilled = False
        if ep and actor:
            for prev in records:
                if prev["clientEp"] == ep and not prev["actor"]:
                    prev["actor"] = actor
                    backfilled = True

        if actor:
            actor_last_seq[actor] = seq_counter
        elif ep:
            actor_last_seq[ANONYMOUS_ACTOR] = seq_counter

        rec = {
            "line": item["line"],
            "kind": item.get("kind", "STATUS"),
            "clientEp": ep,
            "actor": actor,
            "module": (item.get("module") or "").strip().upper(),
        }
        records.append(rec)
        if backfilled:
            return True
        if matches_filter(rec):
            append_log_row(rec)
        return False

    def poll():
        last_stats = None
        last_clients = None
        needs_rerender = False
        had_items = False
        try:
            while True:
                item = ui_queue.get_nowait()
                had_items = True
                if record_log(item):
                    needs_rerender = True
                if item.get("stats") is not None:
                    last_stats = item["stats"]
                if item.get("clients") is not None:
                    last_clients = item["clients"]
        except queue.Empty:
            pass
        if last_stats is not None or last_clients is not None:
            refresh_stats(last_stats, last_clients)
        elif had_items:
            rebuild_left_listbox()
        if needs_rerender:
            render_filtered_logs()
        elif had_items:
            update_log_title()
        root.after(150, poll)

    refresh_stats(server.query_stats_dict(), [])
    startup_line = f"[{datetime.now().strftime('%H:%M:%S')}] Sẵn sàng tiếp nhận kết nối TCP Socket tại {server.primary_display_ip()}:{server.bound_port}"
    startup_rec = {"line": startup_line, "kind": "STATUS", "clientEp": None, "actor": "", "module": ""}
    records.append(startup_rec)
    append_log_row(startup_rec)
    rebuild_left_listbox()
    root.after(150, poll)

    def on_close():
        server.stop()
        root.destroy()

    root.protocol("WM_DELETE_WINDOW", on_close)
    root.mainloop()


def run_cli(server: ChronoVaultSocketServer):
    server.start()
    print("=" * 76, flush=True)
    print("ChronoVault WMS — STANDALONE TCP SOCKET SERVER (NO HTTP / NO API)", flush=True)
    print(f"  - IP LAN máy chủ  : {', '.join(server.lan_ips)}", flush=True)
    print(f"  - Socket phục vụ  : {server.bound_ip}:{server.bound_port} (FD #{server.socket_fd})", flush=True)
    print(f"  - Android Emulator: 10.0.2.2:{server.bound_port}", flush=True)
    print(f"  - Token xác thực  : {server.masked_token()}", flush=True)
    print(f"  - SQLite DB       : {server.database_path}", flush=True)
    print(f"  - Thư mục File    : {server.files_dir}", flush=True)
    print("=" * 76, flush=True)
    try:
        while True:
            threading.Event().wait(1.0)
    except KeyboardInterrupt:
        pass
    finally:
        server.stop()


def main():
    parser = argparse.ArgumentParser(description="ChronoVault Standalone TCP Socket Server")
    parser.add_argument("--host", default="0.0.0.0", help="IP bind cho server socket (mặc định 0.0.0.0)")
    parser.add_argument("--port", type=int, default=DEFAULT_PORT, help="Cổng TCP Socket (mặc định 9090)")
    parser.add_argument("--database", default="server/chronovault_server.sqlite3")
    parser.add_argument("--files-dir", default="server/received_files")
    parser.add_argument("--token", default=os.environ.get("CHRONOVAULT_SYNC_TOKEN", "").strip() or DEFAULT_TOKEN)
    parser.add_argument("--cli", action="store_true", help="Chạy ở chế độ dòng lệnh (không mở cửa sổ GUI)")
    args = parser.parse_args()

    server = ChronoVaultSocketServer(
        host=args.host,
        port=args.port,
        database_path=args.database,
        files_dir=args.files_dir,
        token=args.token,
    )

    if args.cli:
        run_cli(server)
        return

    try:
        run_gui(server)
    except Exception as exc:
        print(f"[WARN] Không khởi chạy được GUI Tkinter ({exc}); chuyển sang chế độ CLI.", flush=True)
        server.stop()
        server.ui_callback = None
        run_cli(server)


if __name__ == "__main__":
    main()
