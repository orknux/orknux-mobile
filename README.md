# Orknux Mobile

The Android client for [orknux-server](https://github.com/orknux/orknux-server). Chat and voice for now; the other
perspectives (Flow, Design, Explore, Workspace) will join it.

<p>
  <img src="docs/screens/2-chats.png" width="200" alt="The chat list">
  <img src="docs/screens/3-chat.png" width="200" alt="A conversation">
  <img src="docs/screens/5-plan.png" width="200" alt="A plan to approve">
  <img src="docs/screens/4-voice.png" width="200" alt="Voice mode">
  <img src="docs/screens/22-channel.png" width="200" alt="A channel with people and agents">
  <img src="docs/screens/17-issue.png" width="200" alt="An issue">
  <img src="docs/screens/18-board.png" width="200" alt="An issue board">
  <img src="docs/screens/20-task.png" width="200" alt="A task and what it did">
  <img src="docs/screens/10-feeds.png" width="200" alt="Feeds">
  <img src="docs/screens/11-article.png" width="200" alt="A feed entry with its summary">
  <img src="docs/screens/13-document.png" width="200" alt="A document in the editor">
  <img src="docs/screens/15-sheet.png" width="200" alt="A sheet">
  <img src="docs/screens/8-agent.png" width="200" alt="An agent's settings">
  <img src="docs/screens/9-tools.png" width="200" alt="An agent's tools">
</p>

## Running it

Open this folder in Android Studio and run `app`, or:

```
./gradlew :app:installDebug
```

Then enter your server's address. A server on your own computer listening only on `127.0.0.1` is reached from
an emulator or a USB phone by tunnelling, with `localhost:8080` as the address:

```
adb reverse tcp:8080 tcp:8080
```

## Checks

```
./gradlew :app:testDebugUnitTest          # the protocol and voice rules, no device needed
./gradlew :app:connectedDebugAndroidTest  # the whole voice loop against a real server
```

The second needs a running device, `adb reverse` as above, and a server with no sign-in whose workspace has
transcription and speech models. It is skipped where there is none. It replaces only the microphone with a
recording, makes one chat and deletes it, and uninstalls the app when it ends, which signs the app out.

`scripts/emu.sh` drives a running emulator (screenshots, taps, what is on screen).

CI (`.github/workflows/ci.yml`) runs the unit tests and builds on every push and pull request. A `v*` tag also
builds the signed APK and publishes the GitHub release. It needs the `ORKNUX_ANDROID_KEYSTORE` (base64),
`ORKNUX_ANDROID_KEYSTORE_PASSWORD`, `ORKNUX_ANDROID_KEY_ALIAS` and `ORKNUX_ANDROID_KEY_PASSWORD` secrets. Releasing is
described in `.claude/skills/cut-release/SKILL.md`; `scripts/screenshots.sh` retakes the pictures in `docs/screens`
against a made-up server, on an emulator only.

## How it is put together

| Package | What it holds |
| --- | --- |
| `core` | The server connection, event streams, sign-in and stored credentials |
| `design` | The web client's tokens, the sky, icons and shared controls |
| `shell` | The perspective registry and navigation |
| `signin` | Connecting and signing in |
| `chat` | The chat perspective |
| `voice` | Turn detection, reading aloud and the voice panel |

**Adding a perspective:** write its screens, describe it as a `Perspective` (see `chat/ChatPerspective.kt`) and
list it in `Perspectives` in `shell/Shell.kt`. The menu at the top left of each perspective lists it, beside the workspaces, and its pin puts it in the bottom bar, where the first five are until somebody changes it.

**The look comes from the web client.** `design/Theme.kt` copies `orknux-ui/src/styles/tokens.css` with the blue
accent, and `OrkIcons.kt` is generated from its SVGs by `scripts/generate_icons.py`. Change them there first.

**The rules come from the server's behaviour**, and where they are not obvious they match the web client's:
`chat/TurnReader.kt` follows `api/chat.ts`, and `voice/` follows `VoiceMode.tsx`, so a workspace's voice settings
mean the same thing on a phone.

## Privacy

The app talks to your Orknux server and nothing else; see [PRIVACY.md](PRIVACY.md). Publishing it on Google Play
is described in [docs/store/PLAY.md](docs/store/PLAY.md).

## License

[Apache License 2.0](LICENSE). The bundled Geist and JetBrains Mono fonts are under the SIL Open Font License; see
[licenses](licenses).
