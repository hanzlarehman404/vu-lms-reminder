# VU LMS Reminder

[![Build](https://github.com/hanzlarehman404/vu-lms-reminder/actions/workflows/build_apk.yaml/badge.svg)](https://github.com/hanzlarehman404/vu-lms-reminder/actions/workflows/build_apk.yaml)
[![Release](https://img.shields.io/github/v/release/hanzlarehman404/vu-lms-reminder?label=Release&color=0D2F62)](https://github.com/hanzlarehman404/vu-lms-reminder/releases)
[![Platform](https://img.shields.io/badge/Platform-Android%207.0%2B%20(API%2024%2B)-00A65A)](https://android.com)
[![Language](https://img.shields.io/badge/Kotlin-1.9-36A3F7?logo=kotlin)](https://kotlinlang.org)
[![UI](https://img.shields.io/badge/UI-Jetpack%20Compose%20M3-36A3F7?logo=jetpackcompose)](https://developer.android.com/compose)
[![License](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

A privacy-first Android application for **Virtual University of Pakistan (VU)** students that connects directly to `vulms.vu.edu.pk` to track academic deadlines, verify submissions automatically, manage fee challans, and provide an authenticated in-app LMS browser—without any intermediary servers.

[![Check latest release](https://img.shields.io/badge/Check%20Latest%20Release-View%20Releases-0D2F62?style=for-the-badge)](https://github.com/hanzlarehman404/vu-lms-reminder/releases)
[![Download & install APK](https://img.shields.io/badge/Download%20%26%20Install-APK-00A65A?style=for-the-badge&logo=android)](https://github.com/hanzlarehman404/vu-lms-reminder/releases/download/v2.1.0/vu-lms-reminder-app-v2.1.0.apk)

---

## Overview

| Property | Value |
|----------|-------|
| **Version** | 2.1.0 |
| **Min SDK** | 24 (Android 7.0) |
| **Target SDK** | 36 (Android 14) |
| **Language** | Kotlin 1.9 |
| **UI Framework** | Jetpack Compose Material 3 |
| **Architecture** | MVVM + Repository + Offline-first Room |
| **Network** | OkHttp 4 + Moshi (HTML/JSON parsing) |
| **Scheduling** | AlarmManager (exact) + WorkManager (periodic) |
| **Database** | Room (SQLite) |
| **Build System** | Gradle Kotlin DSL (KSP, Secrets plugin) |

---

## Core Features

### Activity Dashboard
- **Live nearest-deadline countdown** with millisecond precision
- **Segmented views**: Available Now / Upcoming with tabbed navigation
- **Full-text search** across course codes and titles
- **Category chips**: Assignments, Quizzes, GDBs, Practicals, Activity (informational)
- **Smart filtering**: Only the 4 trackable types trigger alarms/notifications

### Authenticated In-App LMS Browser (`VuLmsWebViewActivity`)
- **Fresh session per launch**: `fetchLoginPage()` → `submitLogin()` handshake before loading target URL
- **Cookie bridge**: Attribute-safe sync between `VuLmsCookieJar` (OkHttp) and Android `CookieManager` preserving `HttpOnly`, `Secure`, domain, path, expiry
- **Loop protection**: Max 1 auto-reauth attempt per launch; manual fallback on failure
- **Error classification**: Distinguishes network/TLS errors from invalid credentials
- **Navigation lockdown**: Only `https://*.vu.edu.pk` allowed; external schemes open in system browser
- **Mobile / Desktop toggle**: Switch the in-app WebView user-agent between mobile and desktop layouts
- **Full viewport**: Icon-only toolbar (Close, Back, Forward, Refresh, Home, Open Externally) + 2dp progress bar

### Daily Routine Alarms (AlarmManager + BootReceiver)
| Routine | Time | Actions |
|---------|------|---------|
| Morning Briefing | 09:00 | Full sync, completion verification, today + tomorrow summary |
| Mid-Day Check | 14:00 | Pending + due-today highlight |
| Evening Reminder | 21:00 | Sync + urgent deadline alarms for items due before midnight |

- **Custom notification icon**: VU + bell vector, dynamically tinted (Info Cyan / Danger Red)
- **Full-screen urgent alarm** (`UrgentAlarmActivity`): Lock-screen wake, looping audio/vibration, actions: Resync, Open LMS, Snooze 15m/30m, Dismiss
- **Fee-challan alarms**: Scheduled reminders for unpaid challans with overdue throttling and urgent due-today alerts
- **Ringtone picker** with preview/stop, reset-to-default, vibration-only mode; dynamic notification channels (API 26+)
- **Permission diagnostics** in Settings: Battery optimization, Auto-run, `SCHEDULE_EXACT_ALARM`, `USE_FULL_SCREEN_INTENT`

### Fee Challans & Account Book
- **Filter pills**: All / Pending (default) / Due Soon / Overdue / Paid
- **Status badges**: `Status: Unpaid` or `Paid: <date>` with challan number, PKR amount, countdown
- **Scheduled fee reminders**: Automatic alarms for unpaid challans with overdue throttling, urgent due-today alarms, and snooze support (15m/30m)
- **One-click account access**: Open the Account Book directly from notifications and in-app actions without re-entering credentials
- **Mobile / Desktop WebView toggle**: Switch the in-app browser user-agent between mobile and desktop layouts for the payment portal
- **Three payment paths**:
  1. **1Bill voucher**: Copies `100225047 + ChallanNo` with banking instructions (Easypaisa, JazzCash, SadaPay, NayaPay, HBL, Meezan, Bank Alfalah, all 1BILL partners)
  2. **Print Challan**: Previews/shares printable voucher via `ChallanPrintPreview.aspx`
  3. **Card (Visa/MasterCard)**: Refreshes session tokens → opens `IPG/Payment.aspx` with strict SSL + browser handoff
- **Deep-linked notifications**: Fee and account-book notifications route directly to the relevant screen/action">

### Student Portal & Offline E-Card
- **Academic profile**: Student ID, Name, Program, CGPA, Effective CGPA, Credits Earned/Exempted, Current Semester (from `CourseSelectionClosed.aspx`)
- **Enrolled subjects**: Parsed from `ProgressTimeline.aspx` tab anchors, merged with calendar-derived courses
- **E-Card PDF**: Downloads from `PrintStudentECard.aspx`, validates `%PDF-` signature (rejects HTML login responses), stored as `<ROLL_NO>.pdf` via `FileProvider` for offline viewing/sharing
- **Quick links**: VU Support System, VU Webmail

### Live Announcements & Documentation
- **Launch-time sync**: Fetches `notifications.json` from GitHub `notifications` branch (cache-busted) + 5-min `WorkManager` foreground checks (`RemoteNotificationSyncWorker`)
- **Offline cache fallback** when network unavailable
- **Dashboard banner** (scrolling) + configurable popups (`once_per_day`, `once_per_id`, `interval`, `always`)
- **In-app docs**: Settings → "View Documentation & Details" fetches latest `README.md` from GitHub with built-in offline fallback
- **Release-name display**: Improved version/release-name presentation in update checks and notification banners

---

## Security & Privacy

| Control | Implementation |
|---------|----------------|
| **Transport** | `android:usesCleartextTraffic="false"` + `network_security_config.xml` (HTTPS-only globally) |
| **TLS** | System CAs + bundled Sectigo Root R46 for `vu.edu.pk` subdomains (API 31/32 fix); standard hostname verification |
| **Credential storage** | `PreferencesManager` → `SharedPreferences` (`vu_lms_app_prefs.xml`) excluded from cloud backup (`backup_rules.xml`) and device-to-device transfer (`data_extraction_rules.xml`) |
| **APK verification** | Installed cert SHA-256 compared against `update.json` on sign-in/update checks |
| **Analytics** | None. No crash reporting, no usage tracking, no PII collection beyond VU LMS auth scope |
| **Permissions** | Minimum required: `INTERNET`, `ACCESS_NETWORK_STATE`, `POST_NOTIFICATIONS`, `VIBRATE`, `WAKE_LOCK`, `SCHEDULE_EXACT_ALARM`, `USE_EXACT_ALARM`, `USE_FULL_SCREEN_INTENT`, `RECEIVE_BOOT_COMPLETED`, `FOREGROUND_SERVICE(_MEDIA_PLAYBACK)`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` |

---

## Architecture

```
┌─────────────────────────────────────────────────────────────────┐
│                      Presentation Layer                         │
│  MainViewModel • Compose Screens • VuLmsWebViewActivity         │
│  (StateFlow UI state, unidirectional data flow)                 │
├─────────────────────────────────────────────────────────────────┤
│                       Repository Layer                          │
│  VuLmsRepository (single source of truth, sync orchestrator)    │
├─────────────────────────────────────────────────────────────────┤
│  ┌──────────────┐  ┌──────────────┐  ┌──────────────────────┐  │
│  │   Local      │  │   Network    │  │    Scheduling        │  │
│  │  Room DB     │  │  VuLms       │  │  AlarmManager        │  │
│  │  ActivityDao │  │  Network     │  │  WorkManager         │  │
│  │  Preferences │  │  Service     │  │  BroadcastReceivers  │  │
│  └──────────────┘  │  CookieJar   │  └──────────────────────┘  │
│                    └──────────────┘                              │
└─────────────────────────────────────────────────────────────────┘
```

### Key Components

| Module | Responsibility |
|--------|----------------|
| `VuLmsRepository` | Login, full sync (calendar → ToDo completion → challans → subjects → profile → avatar → E-Card), alarm reschedule |
| `VuLmsNetworkService` | ASP.NET form auth, HTML/JSON parsing (regex + Moshi), cookie jar ↔ WebView sync, GitHub feed fetching |
| `VuLmsCookieJar` | Persistent cookie store with `HttpOnly`/`Secure` attribute preservation; `syncToAndroidWebView()` bridge |
| `AlarmScheduler` | Exact alarms for routine briefings + per-activity deadline alerts; cancels completed/non-trackable |
| `PreferencesManager` | Encrypted credential storage, theme, ringtone, notification prefs, cached remote data |
| `RemoteNotificationSyncWorker` | Periodic GitHub `notifications.json` fetch with exponential backoff offline handling |

---

## Project Structure

```
vu-lms-reminder/
├── .github/workflows/build_apk.yaml      # CI: debug APK on dev pushes/PRs
├── app/
│   ├── build.gradle.kts                  # minSdk 24, targetSdk 36, JDK 21, KSP, Secrets
│   ├── proguard-rules.pro
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml       # Permissions, components, FileProvider, net security
│       │   ├── java/com/example/
│       │   │   ├── VuLmsApp.kt           # Application, ImageLoader (Coil), boot init
│       │   │   ├── MainActivity.kt       # 5-tab Scaffold, dialogs (update, privacy, auto-sync)
│       │   │   ├── data/
│       │   │   │   ├── local/            # AppDatabase, ActivityDao, PreferencesManager
│       │   │   │   ├── model/            # ActivityEntity, ChallanEntity, StudentProfile...
│       │   │   │   ├── remote/           # VuLmsNetworkService, VuLmsCookieJar, parsers
│       │   │   │   └── repository/       # VuLmsRepository
│       │   │   ├── receiver/             # AlarmScheduler, *BroadcastReceiver, Workers, Service
│       │   │   ├── telemetry/            # Opt-in install ping (no PII)
│       │   │   ├── ui/
│       │   │   │   ├── components/       # Reusable Compose (cards, dialogs, banners, countdown)
│       │   │   │   ├── screens/          # Dashboard, Calendar, AccountBook, StudentPortal, Settings, Login
│       │   │   │   ├── theme/            # M3 Color/Type/Theme (System/VU Light/VU Dark)
│       │   │   │   └── viewmodel/        # MainViewModel
│       │   │   └── util/
│       │   └── res/
│       │       ├── xml/                  # network_security_config, backup_rules, file_paths
│       │       ├── values/               # strings, colors, themes
│       │       ├── drawable/             # Vector icons (VU logo, notification bell)
│       │       ├── mipmap-*/             # App icons
│       │       └── raw/                  # sectigo_root_r46.pem
│       ├── test/                         # JVM unit + Robolectric Compose UI tests
│       └── androidTest/                  # Instrumented tests
├── build.gradle.kts                      # Root: plugins, KSP, Secrets config
├── settings.gradle.kts
├── gradle/libs.versions.toml             # Version catalog
├── gradle.properties
├── .env.example                          # template
├── LICENSE
├── update.json                           # Release metadata (version, SHA-256, changelog)
└── README.md
```

---

## Building from Source

### Prerequisites
- Android Studio **Ladybug / Meerkat** or newer
- **JDK 21** (Temurin/OpenJDK)
- Android SDK **Platform 36** (`compileSdk 36`, `minSdk 24`, `targetSdk 36`)

### Commands
```bash
git clone https://github.com/hanzlarehman404/vu-lms-reminder.git
cd vu-lms-reminder

# Debug APK
./gradlew assembleDebug

# Unit + Robolectric UI tests
./gradlew :app:testDebugUnitTest
```

### CI/CD
- **Workflow**: `.github/workflows/build_apk.yaml`
- **Triggers**: Push/PR to `dev`, manual dispatch
- **Artifacts**: `vu-lms-reminder-app-v2.1.0.apk` uploaded to GitHub Release `v2.1.0`
- **Secrets**: `DEBUG_KEYSTORE_BASE64`, `INGEST_API_KEY`

---

## Configuration

Create `.env` from `.env.example` for local builds:

```bash
cp .env.example .env
```

Release signing uses `signingConfigs.release` with:
- `KEYSTORE_PATH` (env)
- `STORE_PASSWORD` (env)
- `KEY_PASSWORD` (env)
- Alias: `upload`

---

## Contributing

1. **Branch from `dev`** — feature/fix branches, not `default`
2. **Code style** — Kotlin conventions; run `ktlint`/`detekt` if configured
3. **Tests** — Add unit/UI tests for new logic; `./gradlew :app:testDebugUnitTest` must pass
4. **Commits** — Conventional messages (`feat:`, `fix:`, `refactor:`, etc.)
5. **PR target** — `dev` branch; include screenshots for UI changes
6. **Security** — Never commit secrets, keystores, `.env`, or `google-services.json`

---

## License

```
MIT License

Copyright (c) 2024-2026 Hanzla Rehman

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

---

## Disclaimer

**This is an independent, open-source student utility. It is not affiliated with, endorsed by, or connected to the Virtual University of Pakistan.**

- The app interacts with `vulms.vu.edu.pk` via publicly accessible web endpoints. VU may change their portal at any time, potentially breaking functionality.
- Credentials are stored **locally on your device only** (excluded from Android backups/transfers). The developer has **zero access** to your login data.
- Always verify deadlines on the official VU LMS portal. Use at your own risk.

---

## Contact

- **Developer**: [Hanzla Rehman](https://github.com/hanzlarehman404)
- **Repository**: [github.com/hanzlarehman404/vu-lms-reminder](https://github.com/hanzlarehman404/vu-lms-reminder)
- **Issues**: [GitHub Issues](https://github.com/hanzlarehman404/vu-lms-reminder/issues) (also in-app: Settings → Developer & Support → Report an Issue)

---

*v2.1.0 • December 2026*