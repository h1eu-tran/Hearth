# Hearth Agent (Windows)

A small tray app that lets the Hearth tablet control this PC: stats, volume, media, power, launching apps,
keyboard and mouse, an optional screen preview, and Tailscale status.

- One file: `HearthAgent.exe` (self-contained, no .NET install needed). Get it from the
  [latest release](https://github.com/h1eu-tran/Hearth/releases/latest) or build it with
  `dotnet publish src/Hearth.Agent -c Release -r win-x64 --self-contained -p:PublishSingleFile=true -o publish`.
- Settings: `%APPDATA%\Hearth\agent.json`. Log: `%LOCALAPPDATA%\Hearth\agent.log`.
- Certificate: `%LOCALAPPDATA%\Hearth\agent-cert.bin`, protected with Windows DPAPI (only your Windows user can open it).
- Setup steps for the whole system are in [docs/SETUP.vi.md](../docs/SETUP.vi.md).

## Security

- HTTPS on port 7710 with a self-signed certificate. The tablet pins its SHA-256 fingerprint from the pairing QR.
- Every route except `/v1/health` and `/v1/pair` needs `Authorization: Bearer <token>`.
- Pairing only works while the pairing window is open on the PC, for 10 minutes at most. Codes are 6 digits and pair one
  tablet. 5 wrong tries from one address make that address wait a minute. 20 wrong tries from anywhere change the code,
  pause pairing for everyone for a minute and show a tray warning. Both are logged; a new tablet shows a tray notice.
- Tokens are stored only as SHA-256 hashes. Remove a tablet from the tray menu → Tablet đã ghép; its open connection is cut at once.
- The tablet can only open items listed in `agent.json` (`launch`) and apps of the Start menu or installed from a browser or the Riot Client, by id. It can't send a path or a command.
- Closing an app ends all of its processes, also the ones left in the tray. It is told first that Windows is closing and gets 3 seconds to leave, then it is ended like Task Manager's End task. Work it hasn't saved can be lost.
- A web app shares its browser's processes, so closing one closes its windows. Closing a browser while one of its web apps is open closes only the browser's windows.
- Screen preview is off by default. Power, input and apps can be turned off from the tray menu.

## Updates

The agent looks at the latest GitHub release a minute after it starts and then every 6 hours (tray menu → Tự kiểm tra bản mới). Installing waits for a click in the tray menu or on a paired tablet.

1. `update.json` names the version, sizes and SHA-256 hashes. `update.json.sig` is its ECDSA P-256 signature, checked against the key in `Updater.cs`. An older version is never offered.
2. The exe is downloaded to `%LOCALAPPDATA%\Hearth\update` and checked against its hash.
3. The downloaded exe starts as the installer, waits for the agent to quit, and puts itself in the agent's place.
4. The new agent has 45 seconds to open its port. If it doesn't, the old exe comes back and starts again.

Only the one-file exe updates itself, not `dotnet run`. Its folder must be writable.

## Home Assistant over MQTT

The PC shows up in Home Assistant as one device through MQTT discovery (prefix `homeassistant`).
Fill in `host` and `password` under `mqtt` in `agent.json`, then pick **Đọc lại cài đặt MQTT** in the tray menu. No password means MQTT is off.

- Sensors every 30 s: CPU %, RAM %, used % and free GB of each built-in drive, uptime.
- Buttons: Lock, Sleep, Restart, Shutdown. They obey **Cho tắt máy / khởi động lại** in the tray menu, and retained commands are ignored.
- Topics: `hearth/hearth_<pc>/status` (retained, also the Last Will), `/state`, `/command`.
- It reconnects after 2 s, doubling up to 60 s.
- Port 1883 is not encrypted, and anyone who can log in to the broker can shut this PC down. Keep the broker on the home network.

## API (v1)

| Method | Path | Body / query | Reply |
|---|---|---|---|
| GET | `/v1/health` | | `{ok, name, version}` |
| POST | `/v1/pair` | `{code, deviceName}` | `{token, name}` |
| GET | `/v1/info` | | `{hostname, os, version, screenPreview, launch[{id,name,kind}]}` |
| GET | `/v1/update` | | `{version, available?, phase, error?, canInstall}`; `phase` is `idle`, `checking`, `downloading`, `installing` or `failed` |
| POST | `/v1/update/check` | | the same, after looking again |
| POST | `/v1/update` | | 202, then the agent updates and restarts; 409 when this build can't |
| GET | `/v1/stats` | | `{cpu, cpuTemp, gpu, gpuTemp, ramUsedGb, ramTotalGb, diskPercent, netDownKbps, netUpKbps, uptimeSec, disks[{kind, totalGb, freeGb}]}`; `diskPercent` is the Windows drive, `disks` sums all drives per kind: `ssd`, `hdd`, `other` |
| GET/POST | `/v1/audio` | `{volume?, muted?, deviceId?}` | `{volume, muted, device, deviceId, devices[{id, name}]}`; `deviceId` picks where the sound goes |
| POST | `/v1/media` | `{cmd: play_pause\|next\|prev\|stop}` | 204 |
| POST | `/v1/power` | `{action: shutdown\|restart\|sleep\|hibernate\|lock\|logoff\|monitor_off, delaySec}` | 204 |
| GET/POST/DELETE | `/v1/power/timer` | `{inSec}`, 60 to 86400 | `{inSec}`, left out when no timer is set |
| POST | `/v1/launch` | `{id}` | 204 |
| GET | `/v1/apps` | | `[{id, name, running, web}]`, the Start menu's apps, the browsers' web apps and Riot's games |
| POST | `/v1/apps/open` | `{id, name?}` | 204 |
| POST | `/v1/apps/close` | `{id, name?}` | `{asked, stillOpen}`, in processes, or in windows for web apps |
| POST | `/v1/open` | `{url}`, http or https only | 204 |
| POST | `/v1/input/text` | `{text}` | 204 |
| POST | `/v1/input/keys` | `{combo, apps?, times?}` e.g. `Ctrl+Shift+Esc`, `F5`, `Ctrl+-`, `Ctrl+WheelUp`, `U U` (one after the other). With `apps` (`["Photoshop.exe"]`) only while one of them is in front | 204, 409 when another app is in front, 403 when it runs as administrator |
| GET | `/v1/pointer` | – | `{process, x, y}` where the mouse is in the front window, 409 when outside it |
| GET | `/v1/foreground/icon` | `?process=Photoshop.exe` | PNG, or 404 when that app isn't in front |
| GET | `/v1/screen.jpg` | `?w=960&q=60` | JPEG |
| GET | `/v1/tailscale` | | `{running, peers[{name, ip, os, online, self, lastSeen}]}` |
| WS | `/v1/ws` | | see below |

Errors: `{"error": {"code": "...", "message": "..."}}` with a 4xx/5xx status.

WebSocket messages are JSON with a `t` field.
Agent → tablet: `hello`, `stats` (every 2 s), `audio`, `media`, `foreground {app, process, locked}`, `power`, `timer {inSec?}`, `apps {running[{id,name}]}`, plus binary JPEG frames while the screen is on.
Tablet → agent: `mouse {dx,dy}`, `click {button,double}`, `scroll {dy}`, `keys {combo, apps, times, x?, y?}`, `hold {x, y, keys?, button, regrip, apps}` then `drag {dx, dy}` or `drag {x, y}` at least every 2 s, then `release` (places are parts of the front window, 0 to 1), `screen {on,fps}`.

Pairing QR text: `hearth://pair?h=<lan ip>&t=<tailscale ip>&p=7710&c=<code>&s=<sha256>&n=<pc name>`.
There is no mDNS discovery: the QR carries both addresses.

## Old ESP listener

The ESP8266 sketch pings UDP 49999 with `PING_PC_STATUS` and sends `SHUTDOWN_PC_NOW` to turn the PC off.
Tick **Trả lời ESP cũ (UDP 49999)** in the tray menu to have the agent answer it, then stop the old listener.
That protocol has no password, so leave it off if the old listener still runs.

## Tests

`dotnet test tests/Hearth.Agent.Tests` runs the server against a fake Windows bridge (pairing, auth, power,
audio, launch, WebSocket, QR text, ESP ping/pong) and the MQTT link against a broker inside the test.
