# Security

Hearth can turn a PC off, type on it and switch things in a home, so please report problems privately:
open the repo's **Security** tab and choose **Report a vulnerability**. Please don't open a public issue for it.
Only the [latest release](https://github.com/h1eu-tran/Hearth/releases/latest) gets fixes.

## How it is protected

- The PC agent only answers tablets that were paired at the PC, over HTTPS with a certificate the tablet pins. Details: [hearth-agent/README.md](hearth-agent/README.md#security).
- On the tablet, tokens are encrypted with a key in the Android Keystore. They are never part of a backup file.
- Updates are signed when GitHub Actions builds `main`. Both programs check that signature before they install anything, and Android checks the APK's own signature again.

## Good to know

- Keep port 7710 inside your home network or a VPN such as Tailscale. Don't forward it on your router.
- MQTT on port 1883 and Home Assistant over `http://` are not encrypted. Use them only on a network you trust, or over a VPN.
- APKs from before version 0.2 were signed with a key that was public in this repo. Installing a release moves the app to the new key, and Android then refuses anything signed with the old one.
