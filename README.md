# Hearth

**One wall tablet for your smart home and your Windows PC.**

[![Build](https://github.com/h1eu-tran/Hearth/actions/workflows/build-hearth.yml/badge.svg)](https://github.com/h1eu-tran/Hearth/actions/workflows/build-hearth.yml)
[![Release](https://img.shields.io/github/v/release/h1eu-tran/Hearth)](https://github.com/h1eu-tran/Hearth/releases/latest)
[![License: MIT](https://img.shields.io/badge/license-MIT-8ee6b5)](LICENSE)

[Tiếng Việt](README.vi.md)

![Home screen](docs/images/home.webp)

Hearth turns an Android tablet into a control panel. It shows your Home Assistant devices, and controls a Windows PC through a small tray program.
The app and the agent talk to each other directly, with no Hearth account and no Hearth server in between.

## What it does

- **Home:** lights, fans, air purifiers, air conditioners and sensors from Home Assistant, sorted by room.
- **PC:** live stats, volume and sound device, media, power and timers, plus opening and closing apps. It can also wake the PC.
- **Shortcuts for the app in front:** hard-to-reach keys and drag pads for Premiere Pro, After Effects, Photoshop, Illustrator, Excel and others.
- **Scenes and automations:** several steps in one tap, or started by time, sunset, presence, a PC app or any Home Assistant sensor.
- **Calendar:** Google Calendar through Home Assistant, with new and repeating events.
- **Network:** internet, speed, Tailscale and your own services at a glance.
- **Wall mode:** rest screen, brightness by time of day, and a kiosk mode with a PIN.
- **Updates itself:** one tap updates the tablet and the PC, and your settings stay.

The interface is in English and Vietnamese.

| | |
|---|---|
| ![PC](docs/images/pc.webp) | ![Rooms](docs/images/rooms.webp) |
| ![Scenes](docs/images/scenes.webp) | ![Calendar](docs/images/calendar.webp) |

The pictures show the built-in demo home, whose sample names are Vietnamese.

## What you need

- An Android 12 or newer tablet, used in landscape.
- [Home Assistant](https://www.home-assistant.io/) for the smart home part.
- Windows 10 (2004 or newer) or Windows 11, 64-bit, for the PC part.

Each part works without the other. To look around first, you need neither: the app opens in demo mode.

## Install

1. **Tablet:** download `hearth.apk` from the [latest release](https://github.com/h1eu-tran/Hearth/releases/latest) and open it. Android asks once whether to allow installing from that source.
2. **PC:** download `HearthAgent.exe` from the same page, put it in a folder of its own such as `C:\Hearth`, and run it. It isn't signed with a Windows certificate, so SmartScreen warns you: choose **More info**, then **Run anyway**.
3. **Leave the demo:** on the tablet, open **Tablet → Security** and turn **Demo mode** off.
4. **Pair:** on the PC, right-click the green Hearth icon in the tray and choose **Ghép tablet (mã QR)…** (pair a tablet). On the tablet, open **Tablet → Connections** and scan the code.
5. **Home Assistant:** on the same page, enter its address and a long-lived access token.

The agent's tray menu is only in Vietnamese so far. The full guide, from setting up Home Assistant to kiosk mode, is [in Vietnamese](docs/SETUP.vi.md) too. Translations are welcome.

## Updates

The app and the agent look for a new release every few hours and tell you. Nothing is installed until you tap **Update** in **Tablet → Security**, which updates the PC first and then the tablet.
If the new agent doesn't start, the PC goes back to the old one by itself.

## Privacy and security

There is no analytics. Besides your own devices and services, Hearth contacts GitHub for updates, Open-Meteo for the weather, Cloudflare for the speed test, and public DNS servers (1.1.1.1 and 8.8.8.8) to see whether the internet is up.

The agent can control your PC, so it only answers tablets you paired at the PC. Don't open its port (7710) to the internet. See [SECURITY.md](SECURITY.md).

## The code

| Folder | What |
|---|---|
| [`hearth-app`](hearth-app) | Tablet app: Kotlin, Jetpack Compose |
| [`hearth-agent`](hearth-agent) | Windows agent: C#, .NET 10, with its [API](hearth-agent/README.md#api-v1) |
| [`docs`](docs) | Setup guide |

Want to help? Start with [CONTRIBUTING.md](CONTRIBUTING.md).

## License

[MIT](LICENSE). Fonts, icons and app logos have their own terms, see [THIRD_PARTY.md](THIRD_PARTY.md). The logos are trademarks of their owners, and Hearth is not affiliated with them.
