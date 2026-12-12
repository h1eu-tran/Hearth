#!/usr/bin/env python3
"""
Control Deck – PC agent.

Chạy trên PC (Windows là chính). Mở một WebSocket trên mạng LAN để app tablet gửi lệnh:
phím tắt, media, âm lượng, mở app (định nghĩa sẵn trong config.json), gõ chữ, khóa/ngủ/tắt máy.
Đồng thời đẩy thông số CPU/RAM/GPU/mạng/âm lượng về tablet mỗi giây.

Chạy:  python agent.py              (đọc config.json cạnh file này)
       python agent.py --dry-run    (chỉ ghi log, không bấm phím/tắt máy thật – để thử)
"""
from __future__ import annotations

import argparse
import asyncio
import ctypes
import json
import logging
import os
import platform
import secrets
import shutil
import socket
import subprocess
import sys
import time
from pathlib import Path

try:
    import psutil
    from aiohttp import WSMsgType, web
except ImportError:  # pragma: no cover
    print("Thiếu thư viện. Chạy: pip install -r requirements.txt")
    raise

VERSION = "1.0.0"
IS_WIN = os.name == "nt"
FROZEN = getattr(sys, "frozen", False)
HERE = Path(sys.executable).resolve().parent if FROZEN else Path(__file__).resolve().parent
BUNDLE = Path(getattr(sys, "_MEIPASS", HERE))

log = logging.getLogger("agent")

DEFAULT_CONFIG = {
    "host": "0.0.0.0",
    "port": 8765,
    "token": "",
    "stats_interval": 1.0,
    "allow_power": True,
    "allow_text": True,
    "serve_web": True,
    "web_dir": "../android/app/src/main/assets/www",
    "volume_step": 2,
    "actions": {},
}


# --------------------------------------------------------------------------- config
def load_config(path: Path) -> dict:
    example = HERE / "config.example.json"
    if not path.exists():
        base = json.loads(example.read_text(encoding="utf-8")) if example.exists() else dict(DEFAULT_CONFIG)
        base["token"] = secrets.token_urlsafe(18)
        path.write_text(json.dumps(base, indent=2, ensure_ascii=False), encoding="utf-8")
        print(f"Đã tạo {path} với token mới.")
    cfg = dict(DEFAULT_CONFIG)
    cfg.update(json.loads(path.read_text(encoding="utf-8")))
    if not cfg.get("token") or cfg["token"] == "CHANGE_ME":
        cfg["token"] = secrets.token_urlsafe(18)
        raw = json.loads(path.read_text(encoding="utf-8"))
        raw["token"] = cfg["token"]
        path.write_text(json.dumps(raw, indent=2, ensure_ascii=False), encoding="utf-8")
        print(f"Đã tạo token mới trong {path}.")
    return cfg


# --------------------------------------------------------------------------- keyboard (Windows)
VK = {
    "backspace": 0x08, "tab": 0x09, "enter": 0x0D, "return": 0x0D, "shift": 0x10, "ctrl": 0x11, "control": 0x11,
    "alt": 0x12, "pause": 0x13, "capslock": 0x14, "esc": 0x1B, "escape": 0x1B, "space": 0x20,
    "pageup": 0x21, "pgup": 0x21, "pagedown": 0x22, "pgdn": 0x22, "end": 0x23, "home": 0x24,
    "left": 0x25, "up": 0x26, "right": 0x27, "down": 0x28, "printscreen": 0x2C, "prtsc": 0x2C,
    "insert": 0x2D, "ins": 0x2D, "delete": 0x2E, "del": 0x2E, "win": 0x5B, "lwin": 0x5B, "rwin": 0x5C,
    "menu": 0x5D, "apps": 0x5D,
    "num0": 0x60, "num1": 0x61, "num2": 0x62, "num3": 0x63, "num4": 0x64, "num5": 0x65, "num6": 0x66,
    "num7": 0x67, "num8": 0x68, "num9": 0x69, "multiply": 0x6A, "add": 0x6B, "subtract": 0x6D,
    "decimal": 0x6E, "divide": 0x6F, "numlock": 0x90, "scrolllock": 0x91,
    "volume_mute": 0xAD, "volume_down": 0xAE, "volume_up": 0xAF,
    "next": 0xB0, "prev": 0xB1, "stop": 0xB2, "playpause": 0xB3,
    ";": 0xBA, "=": 0xBB, ",": 0xBC, "-": 0xBD, ".": 0xBE, "/": 0xBF, "`": 0xC0,
    "[": 0xDB, "\\": 0xDC, "]": 0xDD, "'": 0xDE,
}
for _i in range(1, 25):
    VK[f"f{_i}"] = 0x6F + _i
for _c in "abcdefghijklmnopqrstuvwxyz":
    VK[_c] = ord(_c.upper())
for _d in "0123456789":
    VK[_d] = ord(_d)

EXTENDED = {0x21, 0x22, 0x23, 0x24, 0x25, 0x26, 0x27, 0x28, 0x2D, 0x2E, 0x5B, 0x5C, 0x5D, 0x6F, 0x90,
            0xAD, 0xAE, 0xAF, 0xB0, 0xB1, 0xB2, 0xB3}

if IS_WIN:
    from ctypes import wintypes

    ULONG_PTR = ctypes.c_size_t

    class KEYBDINPUT(ctypes.Structure):
        _fields_ = [("wVk", wintypes.WORD), ("wScan", wintypes.WORD), ("dwFlags", wintypes.DWORD),
                    ("time", wintypes.DWORD), ("dwExtraInfo", ULONG_PTR)]

    class MOUSEINPUT(ctypes.Structure):
        _fields_ = [("dx", wintypes.LONG), ("dy", wintypes.LONG), ("mouseData", wintypes.DWORD),
                    ("dwFlags", wintypes.DWORD), ("time", wintypes.DWORD), ("dwExtraInfo", ULONG_PTR)]

    class HARDWAREINPUT(ctypes.Structure):
        _fields_ = [("uMsg", wintypes.DWORD), ("wParamL", wintypes.WORD), ("wParamH", wintypes.WORD)]

    class _INPUTUNION(ctypes.Union):
        _fields_ = [("ki", KEYBDINPUT), ("mi", MOUSEINPUT), ("hi", HARDWAREINPUT)]

    class INPUT(ctypes.Structure):
        _fields_ = [("type", wintypes.DWORD), ("u", _INPUTUNION)]

    INPUT_KEYBOARD = 1
    KEYEVENTF_EXTENDEDKEY = 0x0001
    KEYEVENTF_KEYUP = 0x0002
    KEYEVENTF_UNICODE = 0x0004
    _user32 = ctypes.WinDLL("user32", use_last_error=True)
    _user32.SendInput.argtypes = (wintypes.UINT, ctypes.POINTER(INPUT), ctypes.c_int)
    _user32.SendInput.restype = wintypes.UINT

    def _send(inputs: list) -> None:
        arr = (INPUT * len(inputs))(*inputs)
        sent = _user32.SendInput(len(inputs), arr, ctypes.sizeof(INPUT))
        if sent != len(inputs):
            raise OSError(f"SendInput lỗi ({ctypes.get_last_error()}). Nếu cửa sổ đang chạy quyền Admin, hãy chạy agent bằng quyền Admin.")

    def _key(vk: int, up: bool) -> "INPUT":
        flags = (KEYEVENTF_KEYUP if up else 0) | (KEYEVENTF_EXTENDEDKEY if vk in EXTENDED else 0)
        return INPUT(type=INPUT_KEYBOARD, u=_INPUTUNION(ki=KEYBDINPUT(wVk=vk, wScan=0, dwFlags=flags, time=0, dwExtraInfo=0)))

    def _uni(code: int, up: bool) -> "INPUT":
        flags = KEYEVENTF_UNICODE | (KEYEVENTF_KEYUP if up else 0)
        return INPUT(type=INPUT_KEYBOARD, u=_INPUTUNION(ki=KEYBDINPUT(wVk=0, wScan=code, dwFlags=flags, time=0, dwExtraInfo=0)))


def parse_combo(combo: str) -> list[int]:
    keys = []
    for part in combo.lower().replace(" ", "").split("+"):
        if not part:
            continue
        if part not in VK:
            raise ValueError(f"không biết phím '{part}'")
        keys.append(VK[part])
    if not keys:
        raise ValueError("chuỗi phím trống")
    return keys


class Controller:
    """Mọi thao tác chạm tới máy thật nằm ở đây. dry_run = chỉ ghi log."""

    def __init__(self, cfg: dict, dry_run: bool):
        self.cfg = cfg
        self.dry = dry_run or not IS_WIN
        if not IS_WIN and not dry_run:
            log.warning("Không phải Windows: phím tắt/âm lượng/nguồn chỉ được ghi log (chế độ thử).")
        self._ep = None
        self._ep_time = 0.0
        self._pycaw_ok = None

    # ---- phím
    def hotkey(self, keys: str) -> None:
        for combo in [c for c in keys.split(",") if c.strip()]:
            vks = parse_combo(combo)
            if self.dry:
                log.info("[thử] hotkey %s", combo.strip())
                continue
            seq = [_key(v, False) for v in vks] + [_key(v, True) for v in reversed(vks)]
            _send(seq)
            time.sleep(0.03)

    def tap(self, vk: int, times: int = 1) -> None:
        if self.dry:
            log.info("[thử] phím 0x%02X x%d", vk, times)
            return
        _send([_key(vk, False), _key(vk, True)] * times)

    def text(self, text: str) -> None:
        if not self.cfg.get("allow_text", True):
            raise PermissionError("gõ chữ bị tắt trong config")
        if self.dry:
            log.info("[thử] gõ %r", text)
            return
        data = text.encode("utf-16-le")
        units = [int.from_bytes(data[i:i + 2], "little") for i in range(0, len(data), 2)]
        seq = []
        for u in units:
            if u == 0x0A:  # xuống dòng -> Enter
                seq += [_key(0x0D, False), _key(0x0D, True)]
            else:
                seq += [_uni(u, False), _uni(u, True)]
        for i in range(0, len(seq), 200):
            _send(seq[i:i + 200])

    # ---- âm lượng (pycaw nếu có, không thì dùng phím media)
    def _endpoint(self):
        if self.dry or self._pycaw_ok is False:
            return None
        if self._ep is not None and time.time() - self._ep_time < 10:
            return self._ep
        try:
            from pycaw.pycaw import AudioUtilities, IAudioEndpointVolume  # type: ignore
            dev = AudioUtilities.GetSpeakers()
            ep = getattr(dev, "EndpointVolume", None)
            if ep is None:
                from comtypes import CLSCTX_ALL  # type: ignore
                iface = dev.Activate(IAudioEndpointVolume._iid_, CLSCTX_ALL, None)
                ep = ctypes.cast(iface, ctypes.POINTER(IAudioEndpointVolume))
            self._ep, self._ep_time, self._pycaw_ok = ep, time.time(), True
            return ep
        except Exception as e:  # pycaw chưa cài hoặc lỗi COM
            if self._pycaw_ok is None:
                log.info("Không dùng được pycaw (%s). Âm lượng sẽ điều khiển bằng phím media.", e)
            self._pycaw_ok = False
            return None

    def volume_get(self):
        ep = self._endpoint()
        if ep is None:
            return None, None
        try:
            return round(ep.GetMasterVolumeLevelScalar() * 100), bool(ep.GetMute())
        except Exception:
            self._ep = None
            return None, None

    def volume(self, key: str, value=None) -> None:
        step = int(self.cfg.get("volume_step", 2))
        ep = self._endpoint()
        if key == "mute":
            if ep is not None:
                ep.SetMute(0 if ep.GetMute() else 1, None)
            else:
                self.tap(VK["volume_mute"])
        elif key in ("up", "down"):
            if ep is not None:
                cur = ep.GetMasterVolumeLevelScalar()
                ep.SetMasterVolumeLevelScalar(max(0.0, min(1.0, cur + (step if key == "up" else -step) / 100)), None)
            else:
                self.tap(VK["volume_up" if key == "up" else "volume_down"])
        elif key == "set":
            v = max(0, min(100, int(float(value))))
            if ep is not None:
                ep.SetMasterVolumeLevelScalar(v / 100, None)
                if v > 0 and ep.GetMute():
                    ep.SetMute(0, None)
            else:  # không có pycaw: hạ hết rồi tăng dần (mỗi nấc Windows = 2%)
                self.tap(VK["volume_down"], 50)
                self.tap(VK["volume_up"], round(v / 2))
        else:
            raise ValueError(f"volume key không hợp lệ: {key}")

    # ---- nguồn
    def power(self, key: str) -> None:
        if key != "lock" and key != "monitor_off" and not self.cfg.get("allow_power", True):
            raise PermissionError("lệnh nguồn bị tắt trong config")
        if self.dry:
            log.info("[thử] power %s", key)
            return
        if key == "lock":
            ctypes.windll.user32.LockWorkStation()
        elif key == "monitor_off":
            ctypes.windll.user32.PostMessageW(0xFFFF, 0x0112, 0xF170, 2)
        elif key == "sleep":
            # Nếu Hibernate đang bật, lệnh này sẽ ngủ đông. Tắt bằng: powercfg /h off
            subprocess.Popen(["rundll32.exe", "powrprof.dll,SetSuspendState", "0,1,0"])
        elif key == "shutdown":
            subprocess.Popen(["shutdown", "/s", "/t", "0"])
        elif key == "restart":
            subprocess.Popen(["shutdown", "/r", "/t", "0"])
        elif key == "logoff":
            subprocess.Popen(["shutdown", "/l"])
        else:
            raise ValueError(f"power key không hợp lệ: {key}")

    # ---- action đặt tên trong config
    def run(self, name: str) -> None:
        actions = self.cfg.get("actions") or {}
        if name not in actions:
            raise ValueError(f"không có action '{name}' trong config.json của agent")
        a = actions[name]
        kind = a.get("type", "open")
        if kind == "hotkey":
            return self.hotkey(a["keys"])
        if kind == "text":
            return self.text(a["text"])
        if self.dry:
            log.info("[thử] run %s -> %s", name, a)
            return
        if kind == "open":
            target = os.path.expandvars(a["target"])
            if IS_WIN:
                os.startfile(target)  # type: ignore[attr-defined]
            else:
                subprocess.Popen(["xdg-open", target])
        elif kind == "exec":
            cmd = [os.path.expandvars(c) for c in a["cmd"]]
            flags = 0x00000008 if IS_WIN and a.get("detached", True) else 0  # DETACHED_PROCESS
            subprocess.Popen(cmd, cwd=a.get("cwd"), creationflags=flags)
        else:
            raise ValueError(f"action type không hỗ trợ: {kind}")


# --------------------------------------------------------------------------- stats
class Stats:
    def __init__(self):
        psutil.cpu_percent(interval=None)
        self.last_net = psutil.net_io_counters()
        self.last_t = time.time()
        self.gpu: dict = {}
        self.nvsmi = shutil.which("nvidia-smi")
        if not self.nvsmi and IS_WIN:
            p = Path(os.environ.get("ProgramFiles", r"C:\Program Files")) / "NVIDIA Corporation" / "NVSMI" / "nvidia-smi.exe"
            if p.exists():
                self.nvsmi = str(p)
        self.sys_disk = os.environ.get("SystemDrive", "C:") + "\\" if IS_WIN else "/"

    def read_gpu(self) -> None:
        if not self.nvsmi:
            return
        try:
            out = subprocess.run(
                [self.nvsmi, "--query-gpu=utilization.gpu,temperature.gpu,memory.used,memory.total",
                 "--format=csv,noheader,nounits"],
                capture_output=True, text=True, timeout=3,
                creationflags=0x08000000 if IS_WIN else 0,  # CREATE_NO_WINDOW
            ).stdout.strip().splitlines()[0]
            util, temp, used, total = [float(x) for x in out.split(",")]
            self.gpu = {"gpu": util, "gpu_temp": temp, "vram": used / total * 100 if total else None}
        except Exception:
            self.gpu = {}

    def snapshot(self) -> dict:
        now = time.time()
        net = psutil.net_io_counters()
        dt = max(0.001, now - self.last_t)
        vm = psutil.virtual_memory()
        d = {
            "type": "stats",
            "cpu": psutil.cpu_percent(interval=None),
            "ram": vm.percent,
            "ram_used": vm.used,
            "ram_total": vm.total,
            "net_down": (net.bytes_recv - self.last_net.bytes_recv) / dt,
            "net_up": (net.bytes_sent - self.last_net.bytes_sent) / dt,
        }
        try:
            d["disk"] = psutil.disk_usage(self.sys_disk).percent
        except Exception:
            pass
        self.last_net, self.last_t = net, now
        d.update(self.gpu)
        return d


# --------------------------------------------------------------------------- server
class Agent:
    def __init__(self, cfg: dict, dry_run: bool):
        self.cfg = cfg
        self.ctl = Controller(cfg, dry_run)
        self.stats = Stats()
        self.clients: set[web.WebSocketResponse] = set()

    def dispatch(self, m: dict) -> None:
        action = m.get("action")
        if action == "hotkey":
            self.ctl.hotkey(str(m["keys"]))
        elif action == "media":
            key = str(m.get("key", "playpause"))
            if key not in ("playpause", "next", "prev", "stop"):
                raise ValueError(f"media key không hợp lệ: {key}")
            self.ctl.tap(VK[key])
        elif action == "volume":
            self.ctl.volume(str(m.get("key")), m.get("value"))
        elif action == "run":
            self.ctl.run(str(m.get("name")))
        elif action == "text":
            self.ctl.text(str(m.get("text", "")))
        elif action == "power":
            self.ctl.power(str(m.get("key")))
        else:
            raise ValueError(f"action không hỗ trợ: {action}")

    async def ws_handler(self, request: web.Request) -> web.WebSocketResponse:
        ws = web.WebSocketResponse(heartbeat=20)
        await ws.prepare(request)
        peer = request.remote
        try:
            first = await asyncio.wait_for(ws.receive(), timeout=5)
            msg = json.loads(first.data) if first.type == WSMsgType.TEXT else {}
        except Exception:
            await ws.close()
            return ws
        if msg.get("type") != "auth" or not secrets.compare_digest(str(msg.get("token", "")), self.cfg["token"]):
            log.warning("Sai token từ %s", peer)
            await ws.send_json({"type": "auth_failed"})
            await asyncio.sleep(1)
            await ws.close()
            return ws
        log.info("Tablet kết nối: %s", peer)
        await ws.send_json({
            "type": "hello", "version": VERSION, "host": socket.gethostname(), "platform": platform.system(),
            "actions": sorted((self.cfg.get("actions") or {}).keys()),
        })
        self.clients.add(ws)
        try:
            async for raw in ws:
                if raw.type != WSMsgType.TEXT:
                    continue
                try:
                    m = json.loads(raw.data)
                except ValueError:
                    continue
                if m.get("type") != "cmd":
                    continue
                res = {"type": "result", "id": m.get("id"), "ok": True}
                try:
                    log.info("Lệnh từ %s: %s", peer, {k: v for k, v in m.items() if k not in ("type", "id")})
                    # Âm lượng dùng COM nên chạy ở luồng chính; còn lại cũng nhanh nên chạy trực tiếp.
                    self.dispatch(m)
                except Exception as e:
                    res = {"type": "result", "id": m.get("id"), "ok": False, "error": str(e)}
                    log.warning("Lệnh lỗi: %s", e)
                await ws.send_json(res)
        finally:
            self.clients.discard(ws)
            log.info("Tablet ngắt kết nối: %s", peer)
        return ws

    async def stats_loop(self) -> None:
        interval = float(self.cfg.get("stats_interval", 1.0))
        loop = asyncio.get_running_loop()
        tick = 0
        while True:
            await asyncio.sleep(interval)
            if not self.clients:
                continue
            if tick % 2 == 0 and self.stats.nvsmi:
                await loop.run_in_executor(None, self.stats.read_gpu)
            tick += 1
            snap = self.stats.snapshot()
            vol, muted = self.ctl.volume_get()
            if vol is not None:
                snap["volume"] = 0 if muted else vol
                snap["muted"] = muted
            for ws in list(self.clients):
                try:
                    await ws.send_json(snap)
                except Exception:
                    self.clients.discard(ws)

    def make_app(self) -> web.Application:
        app = web.Application()
        app.router.add_get("/ws", self.ws_handler)
        app.router.add_get("/health", lambda r: web.json_response({"ok": True, "version": VERSION}))
        if self.cfg.get("serve_web", True):
            web_dir = BUNDLE / "www" if FROZEN else (HERE / self.cfg.get("web_dir", "")).resolve()
            if (web_dir / "index.html").exists():
                async def index(_r):
                    return web.FileResponse(web_dir / "index.html")
                app.router.add_get("/", index)
                app.router.add_static("/", web_dir, show_index=False)
            else:
                log.info("Không thấy giao diện web ở %s (bỏ qua).", web_dir)

        async def start_bg(app_):
            app_["stats_task"] = asyncio.create_task(self.stats_loop())

        async def stop_bg(app_):
            app_["stats_task"].cancel()

        app.on_startup.append(start_bg)
        app.on_cleanup.append(stop_bg)
        return app


def lan_ips() -> list[str]:
    ips = []
    for addrs in psutil.net_if_addrs().values():
        for a in addrs:
            if a.family == socket.AF_INET and not a.address.startswith(("127.", "169.254.")):
                ips.append(a.address)
    return ips


def main() -> None:
    ap = argparse.ArgumentParser(description="Control Deck PC agent")
    ap.add_argument("--config", default=str(HERE / "config.json"))
    ap.add_argument("--dry-run", action="store_true", help="chỉ ghi log, không thao tác thật")
    args = ap.parse_args()

    handlers = [logging.StreamHandler(sys.stdout)] if sys.stdout else []
    handlers.append(logging.FileHandler(HERE / "agent.log", encoding="utf-8"))
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(message)s", handlers=handlers)

    cfg = load_config(Path(args.config))
    agent = Agent(cfg, args.dry_run)
    port = int(cfg["port"])
    log.info("Control Deck agent %s – cổng %d%s", VERSION, port, " (chế độ thử)" if agent.ctl.dry else "")
    for ip in lan_ips():
        log.info("  Trên tablet nhập: ws://%s:%d/ws", ip, port)
    log.info("  Token nằm trong %s", args.config)
    web.run_app(agent.make_app(), host=cfg["host"], port=port, print=None)


if __name__ == "__main__":
    main()
