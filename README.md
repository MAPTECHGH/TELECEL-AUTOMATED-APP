# Telecel Relay (Android)

Private Android app for the Telecel Data Portal website. Developed by **M-AVETECH IT SERVICES**
(www.mavetechservices.com · WhatsApp https://wa.me/maptechgh).

It does two jobs:
1. **Relay** – sends the website's Telecel requests (sign-in, OTP, balances, orders) from this phone's own internet,
   inside a hidden browser window on Telecel's portal, and forwards Telecel's sign-in SMS.
2. **Admin companion** – view-only Home dashboard, Orders (search, filters, details with timeline), Activity
   (Telecel log, phone requests), with app lock, notifications and light/dark theme.

Distribution: **private APK** (installed directly). Not for Google Play as it stands – see *Play Store* below.

## Build and test

Everything is built by GitHub Actions on every push (`.github/workflows/build.yml`):

| Job | What it runs | Output |
|---|---|---|
| build | `gradle testDebugUnitTest lintDebug assembleRelease bundleRelease` | Artifact **TelecelRelay**: `TelecelRelay.apk`, `TelecelRelay.aab`, `lint-report.html` |
| journey | Installs the debug build on an Android 14 emulator and runs `AppFlowTest` against a fake website | Artifact **journey-screenshots** (also printed in the log) |

Locally (Android Studio / JDK 17, Gradle 8.11): `gradle testDebugUnitTest lintDebug assembleRelease bundleRelease`.

Last verified run (12 Dec 2026): build ✓ (8/8 unit tests, lint 0 errors), journey ✓ (`OK (1 test)`, 13 screenshots).

## Configuration

Nothing secret is built into the app. Pairing gives each phone its own key (stored encrypted in the Android Keystore).

| Where | Setting | Purpose |
|---|---|---|
| Website → Admin → Relay phone | QR code login / Make pairing code | Connect a phone (QR: one-time, 2 minutes; code: 8 digits, 15 minutes) |
| Website → Admin → Relay phone → App settings | Lowest app build allowed | Older builds show "Update needed" (the relay keeps running) |
| 〃 | Notice on the app's Home screen | Optional message |
| 〃 | Update link for old app builds | Where "Download the update" goes (e.g. this repo's Actions page) |
| GitHub secrets (optional) | `RELAY_KEYSTORE_PATH`, `RELAY_KEYSTORE_PASSWORD`, `RELAY_KEY_ALIAS`, `RELAY_KEY_PASSWORD` | Use your own signing key instead of `relay.keystore` |

Keep `relay.keystore`: every update must be signed with the same key to install over the old app.

## Website endpoints used (all signed with the phone's key: X-Relay-Device, X-Relay-Time, X-Relay-Sign)

`/relay-app/pair` (unsigned, one-time code) · `/poll` · `/result` · `/sms` · `/summary` · `/orders` · `/order` · `/activity`.
Orders/Activity/Summary need the phone to be paired from an **active admin** account (QR code login or a code made by that admin);
removing admin rights or removing the phone on the site cuts access immediately (403 / 401).

## Screens

| Screen | Status |
|---|---|
| Splash (Android splash API, site logo) | Done |
| Welcome (3 pages, explains each permission before asking) | Done |
| Pair: QR code login (Google code scanner, no camera permission) + 8-digit code + `telecelrelay://pair` link with confirmation | Done (QR camera not testable on the emulator) |
| Home: relay status, Test/Reload, notice, today's numbers, waiting/review (tap → filtered orders), Telecel accounts and package balances with read time, developer card | Done |
| Orders: search, status chips, 20 per page, details with full timeline | Done, view-only |
| Activity: Telecel log / phone requests, paged | Done |
| Phone: relay start/stop, Telecel page state, permissions with reasons | Done |
| More: theme, app lock, notification switches, About + developer, Privacy, Unpair | Done |
| Removed on the site / Update needed | Done |
| Developer popup on first open | Done |
| Actions on orders (refund, resend, mark delivered) | Not included (view-only by request) |

## Manual QA checklist (real phone)

- [ ] Install over 1.x: pairing kept, relay keeps running.
- [ ] Fresh install: welcome → QR code login from the website → Home shows your site and admin name.
- [ ] Allow SMS, notifications, battery: Phone tab shows ✓ for all three.
- [ ] Website → Relay phone → **Test through the phone** says Working.
- [ ] Telecel accounts → Sign in (send OTP): the phone reads the SMS and the account signs in.
- [ ] Place a small order: Orders shows it Processing → Delivered; details show "Picked up by the relay phone".
- [ ] Turn on App lock, close the app for over a minute, reopen: fingerprint / PIN asked.
- [ ] Switch Wi-Fi off for 3 minutes: "Relay can't reach the website" notification; back on: it clears.
- [ ] Remove the phone on the website: app shows "This phone was removed".
- [ ] Dark theme, larger font size (Android settings), small phone: nothing cut off.

## Known limitations

- Not testable here: real Telecel portal/firewall, real SMS, real QR camera scan, real phone battery behaviour.
- Lint style warnings remain (KTX suggestions, newer library versions, monochrome themed icon); no errors.
- The themed (monochrome) icon is not provided: the logo is full colour.

## Play Store

Kept private by decision. Blockers if that changes: RECEIVE_SMS is not allowed for this use (Play's SMS policy),
the Telecel logo/name needs Telecel's permission (impersonation policy), and the app's purpose would need review.
Technically ready otherwise: targets API 36, signed .aab, no cleartext traffic, no backups of the key, privacy text in-app.
Before any submission, check current requirements in the Play Console Help Centre.
