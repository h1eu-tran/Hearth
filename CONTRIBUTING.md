# Contributing

Bug reports, ideas and pull requests are welcome, in English or Vietnamese. For a larger change, open an issue first so we can agree on the approach.

## Set up

| Part | Needs | Build and test |
|---|---|---|
| `hearth-app` | JDK 17, Android SDK 36 | `./gradlew assembleDebug testDebugUnitTest :core:model:test :integrations:test` |
| `hearth-agent` | Windows, .NET 10 SDK | `dotnet build src/Hearth.Agent` and `dotnet test tests/Hearth.Agent.Tests` |

No smart home is needed: the app starts in demo mode with a pretend home and PC.
`./gradlew :app:recordRoborazziDebug` draws every screen to `app/build/outputs/roborazzi`.

A debug build is signed with your own key, so it can't be installed over a release. Uninstall the release first, after exporting a backup.

## Pull requests

- Keep one topic per pull request, and add a test for logic you change.
- Every text a user sees is there twice: `tr("Tiếng Việt", "English")`.
- Attach a picture when the interface changes.
- Never commit tokens, passwords, keys, or addresses of a real home.

Your contribution is published under the [MIT License](LICENSE).

## Releases

Every merge to `main` that touches the app or the agent builds, signs and publishes a release (`.github/workflows/build-hearth.yml`).
The keys are Actions secrets: `HEARTH_KEYSTORE_B64`, `HEARTH_KEYSTORE_PASSWORD` and `HEARTH_UPDATE_KEY`.
A fork that wants releases of its own needs its own keys, and its own address and public key in `Releases.kt` and `Updater.cs`.
