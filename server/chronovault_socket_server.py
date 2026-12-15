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
        self._ip_counts: dict[str, int] = {}
        self._client_sockets: set[socket.socket] = set()
        self._client_threads: set[threading.Thread] = set()

    def primary_display_ip(self) -> str:
        if self.bound_ip not in ("0.0.0.0", "::", ""):
            return self.bound_ip
        return self.lan_ips[0] if self.lan_ips else "127.0.0.1"

    def _emit(self, kind: str, message: str, stats: dict | None = None, client_ep: str | None = None):
        ts = datetime.now().strftime("%H:%M:%S")
        line = f"[{ts}] {sanitize_log_text(message, 500)}"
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
                self._client_threads.discard(threading.current_thread())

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
            if is_keepalive and actor_label:
                with self._clients_lock:
                    self.active_clients[client_ep] = f"{actor_label} · FD #{client_sock.fileno()}"
            stats = self.query_stats_dict()
            reply = self._base_reply(
                client_sock,
                client_ep,
                "PING",
                True,
                f"PONG từ Socket Server {self.primary_display_ip()}:{self.bound_port} (FD #{self.socket_fd})",
            )
            reply["data"] = stats
            if is_keepalive:
                if header.get("initial") is True:
                    who = f" ({actor_label})" if actor_label else ""
                    self._emit("CONNECT", f"[SESSION] Client {client_ep}{who} đang giữ kết nối TCP Socket trực tuyến", stats, client_ep=client_ep)
            else:
                self._emit("PACKET", f"[PING] {client_ep} -> Trả PONG + thông số Server ({stats['totalEvents']} sự kiện, {stats['totalFiles']} file)", stats, client_ep=client_ep)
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
        self._emit(
            "EVENT",
            f"[EVENT] {client_ep} -> [{module}] #{sequence} {safe_type} ({safe_agg}) "
            f"| {safe_actor}: {safe_summary} [{status_label}]",
            stats,
            client_ep=client_ep,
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
        self._emit("STRING", f"[STRING] {client_ep} ({actor}/{module}) gửi: \"{sanitize_log_text(raw_text, 160)}\" -> Trả kết quả: {sanitize_log_text(processed_text, 200)}", stats, client_ep=client_ep)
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
        self._emit("FILE", f"[FILE] {client_ep} ({actor}/{module}) -> {summary_msg}", stats, client_ep=client_ep)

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
    from tkinter import scrolledtext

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
    root.geometry("980x640")
    root.configure(bg="#0F172A")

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
    tk.Label(
        left_frame,
        text="Client đang kết nối (Nhấn để lọc)",
        fg="#E2E8F0",
        bg="#1E293B",
        font=("Segoe UI", 10, "bold"),
        pady=6,
    ).pack(anchor="w", padx=8)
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
    right_hdr.pack(fill=tk.X, padx=8, pady=6)
    log_title_var = tk.StringVar(value="Nhật ký tổng hợp (Tất cả Client)")
    tk.Label(
        right_hdr,
        textvariable=log_title_var,
        fg="#E2E8F0",
        bg="#1E293B",
        font=("Segoe UI", 10, "bold"),
    ).pack(side=tk.LEFT)
    btn_show_all = tk.Button(
        right_hdr,
        text="Xem tất cả",
        bg="#334155",
        fg="#F8FAFC",
        relief=tk.FLAT,
        font=("Segoe UI", 8, "bold"),
        padx=8,
        pady=2,
    )
    btn_show_all.pack(side=tk.RIGHT)

    log_box = scrolledtext.ScrolledText(right_frame, bg="#0B1220", fg="#E2E8F0", font=("Consolas", 9), state=tk.DISABLED)
    log_box.pack(fill=tk.BOTH, expand=True, padx=8, pady=(0, 8))
    body.add(right_frame)

    all_logs: deque[str] = deque(maxlen=2000)
    client_logs: dict[str, deque[str]] = {}
    client_order: deque[str] = deque()
    row_to_ep: list[str | None] = [None]
    latest_active_clients: list[str] = []
    selected_ep: str | None = None
    max_recent_clients = 100

    def update_log_title():
        if selected_ep is None:
            log_title_var.set("Nhật ký tổng hợp (Tất cả Client)")
            return
        active_eps = {c.split(" ", 1)[0] for c in latest_active_clients}
        state_lbl = "Đang kết nối" if selected_ep in active_eps else "Đã ngắt kết nối"
        count = len(client_logs.get(selected_ep, ()))
        log_title_var.set(f"Nhật ký Client {selected_ep} ({state_lbl} · {count} dòng)")

    def append_log(line: str):
        log_box.configure(state=tk.NORMAL)
        log_box.insert(tk.END, line + "\n")
        total_lines = int(log_box.index("end-1c").split(".")[0])
        if total_lines > 2000:
            log_box.delete("1.0", f"{total_lines - 1800}.0")
        log_box.see(tk.END)
        log_box.configure(state=tk.DISABLED)

    def render_selected_logs():
        entries = all_logs if selected_ep is None else client_logs.get(selected_ep, ())
        log_box.configure(state=tk.NORMAL)
        log_box.delete("1.0", tk.END)
        if entries:
            log_box.insert(tk.END, "\n".join(entries) + "\n")
            log_box.see(tk.END)
        log_box.configure(state=tk.DISABLED)
        update_log_title()

    def rebuild_client_listbox():
        active_eps: set[str] = set()
        clients_list.delete(0, tk.END)
        row_to_ep.clear()

        clients_list.insert(tk.END, "[Tất cả Client] (Toàn bộ nhật ký)")
        row_to_ep.append(None)

        for item in latest_active_clients:
            ep = item.split(" ", 1)[0]
            active_eps.add(ep)
            clients_list.insert(tk.END, f"● {item}")
            row_to_ep.append(ep)

        for ep in reversed(client_order):
            if ep not in active_eps and ep in client_logs:
                clients_list.insert(tk.END, f"○ {ep} (Đã đóng · {len(client_logs[ep])} dòng)")
                row_to_ep.append(ep)

        target_idx = 0
        if selected_ep is not None and selected_ep in row_to_ep:
            target_idx = row_to_ep.index(selected_ep)
        clients_list.selection_clear(0, tk.END)
        clients_list.selection_set(target_idx)
        clients_list.activate(target_idx)
        update_log_title()

    def select_client_ep(new_ep: str | None):
        nonlocal selected_ep
        if selected_ep == new_ep:
            return
        selected_ep = new_ep
        render_selected_logs()
        rebuild_client_listbox()

    def on_client_select(_event=None):
        sel = clients_list.curselection()
        if not sel:
            return
        idx = sel[0]
        if 0 <= idx < len(row_to_ep):
            select_client_ep(row_to_ep[idx])

    clients_list.bind("<<ListboxSelect>>", on_client_select)
    btn_show_all.configure(command=lambda: select_client_ep(None))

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
            rebuild_client_listbox()

    def record_log(item: dict):
        line = item["line"]
        ep = item.get("clientEp")
        all_logs.append(line)
        if ep:
            buf = client_logs.get(ep)
            if buf is None:
                buf = deque(maxlen=500)
                client_logs[ep] = buf
                client_order.append(ep)
                active_eps = {c.split(" ", 1)[0] for c in latest_active_clients}
                while len(client_logs) > max_recent_clients and client_order:
                    oldest = client_order[0]
                    if oldest != selected_ep and oldest not in active_eps:
                        client_order.popleft()
                        client_logs.pop(oldest, None)
                    else:
                        break
            buf.append(line)
        if selected_ep is None or selected_ep == ep:
            append_log(line)
            update_log_title()

    def poll():
        last_stats = None
        last_clients = None
        try:
            while True:
                item = ui_queue.get_nowait()
                record_log(item)
                if item.get("stats") is not None:
                    last_stats = item["stats"]
                if item.get("clients") is not None:
                    last_clients = item["clients"]
        except queue.Empty:
            pass
        if last_stats is not None or last_clients is not None:
            refresh_stats(last_stats, last_clients)
        root.after(150, poll)

    refresh_stats(server.query_stats_dict(), [])
    startup_line = f"[{datetime.now().strftime('%H:%M:%S')}] Sẵn sàng tiếp nhận kết nối TCP Socket tại {server.primary_display_ip()}:{server.bound_port}"
    all_logs.append(startup_line)
    append_log(startup_line)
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
