# Publishing on Google Play

What the Play Console asks for, and where this repository already has the answer. The listing itself (text,
icon, feature graphic, screenshots, what's new) lives in `fastlane/metadata/android/en-US/`, in the layout
fastlane's `supply` and F-Droid both read; `scripts/store_graphics.py` draws its pictures.

## Once, before the first release

1. **Developer account.** A personal account made after November 2023 has to run a *closed test* with at least
   12 testers for 14 days in a row before production is unlocked. An organisation account does not.
2. **Create the app.** Name `Orknux`, app (not game), free. The package name is
   `io.mszymanski.orknux.mobile` and can never change once a bundle is uploaded.
3. **Play App Signing, with the key the GitHub releases already use.** In *Test and release → App integrity*,
   choose to use your own key, "Export and upload a key from Java keystore", and follow its steps with the
   Play Encrypt Private Key tool and the same keystore CI signs with. Then an APK from GitHub and the Play Store's
   version are signed alike and update each other. Never upload a key that is not backed up: a lost signing key
   means a new app.
4. **First bundle by hand.** Take `orknux-mobile-X.Y.Z.aab` from the GitHub release (CI attaches it) and upload
   it to the *Internal testing* track. Uploads can be automated afterwards; the first cannot.

## Store listing

| Field | From |
|---|---|
| App name | `title.txt` |
| Short description (80) | `short_description.txt` |
| Full description (4000) | `full_description.txt` |
| App icon 512 × 512 | `images/icon.png` |
| Feature graphic 1024 × 500 | `images/featureGraphic.png` |
| Phone screenshots | `images/phoneScreenshots/` |
| Release notes ("What's new", 500) | `changelogs/<versionCode>.txt` |
| Category | Productivity |
| Contact website | https://github.com/orknux/orknux-mobile |
| Contact email | Required by Play, and shown on the listing: yours to fill in |
| Privacy policy | https://github.com/orknux/orknux-mobile/blob/main/PRIVACY.md |

## App content

**App access: all or some functionality is restricted.** The app does nothing without an Orknux server, so the
reviewer needs one. Every update can be reviewed, so it must keep working for as long as the app is listed.
Text to paste, once the demo server exists:

> Orknux Mobile is the client for a self-hosted server. To review it:
> 1. Open the app. On "Connect to Orknux", enter the address `<demo server address>` and tap Continue.
> 2. Sign in with username `<reviewer username>` and password `<reviewer password>`.
> 3. The chat list opens on a demo workspace. Open any chat, or tap + New to talk to an agent. The Agents tab
>    shows each agent's settings. Voice mode is the waveform button in a chat.

**Ads:** no ads.

**Content rating:** a utility/productivity app. The answers that matter: users can talk to each other or
to AI through it (yes: it is a chat with AI agents); it shares no location; no purchases.

**Target audience:** 18 and over. Not designed for children.

**AI-generated content.** Play's policy on apps that generate content with AI asks that people can report
offensive output from inside the app. The answers here come from models on the person's own server, which
they or their organisation configure; say so in the declaration. If review insists, the answer is a "Report"
action on an agent's answer, which the app does not have yet.

**Data safety.** "Collected" in Play's sense means sent off the phone by the app. The app sends what follows
to the server the user chose, which its developer neither runs nor sees; the honest answers are still "collected",
because it leaves the device:

| Data type | Collected | Shared | Why | Optional |
|---|---|---|---|---|
| Messages (in-app messages) | Yes | No | App functionality | No |
| Photos | Yes | No | App functionality | Yes |
| Files and docs | Yes | No | App functionality | Yes |
| Audio (voice or sound recordings) | Yes | No | App functionality | Yes |
| User IDs / account info (the server's sign-in) | Yes | No | App functionality, account management | No |

- *Is all data encrypted in transit?* **No**: a server on a home network may be plain HTTP. Answer yes only if
  the app is changed to refuse HTTP.
- *Can users ask for their data to be deleted?* Through the server: chats are deleted from the app and from
  the server together; the account belongs to the server's operator. Link to `PRIVACY.md`.
- No location, contacts, health, financial, device IDs, app activity or diagnostics are collected.

**Permissions.** `RECORD_AUDIO` (voice mode and dictation) and `INTERNET` need no declaration form. The camera
is the phone's own app through an intent, so the app holds no camera permission.

**News app:** no. **Government app:** no. **Financial features:** none. **Health:** none.

## Every release after that

The release skill (`.claude/skills/cut-release`) cuts the version, and CI attaches the signed `.aab` to the
GitHub release next to the APK. Then:

1. Write `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt` before the release commit (500
   characters at most; the store shows it as "What's new").
2. Upload the `.aab` to a track in the Play Console, or automate it later with a service account and
   `fastlane supply`.
