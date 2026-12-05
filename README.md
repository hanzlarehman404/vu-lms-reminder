# VU LMS Reminder

[![Build](https://github.com/hanzlarehman404/vu-lms-reminder/actions/workflows/build_apk.yaml/badge.svg)](https://github.com/hanzlarehman404/vu-lms-reminder/actions/workflows/build_apk.yaml)
[![Release](https://img.shields.io/github/v/release/hanzlarehman404/vu-lms-reminder?label=Release&color=0D2F62)](https://github.com/hanzlarehman404/vu-lms-reminder/releases)
[![Platform](https://img.shields.io/badge/Platform-Android%207.0%2B%20(API%2024%2B)-00A65A)](https://android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.2-36A3F7?logo=kotlin)](https://kotlinlang.org)
[![UI](https://img.shields.io/badge/UI-Jetpack%20Compose%20M3-36A3F7?logo=jetpackcompose)](https://developer.android.com/compose)
[![License](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

A privacy-first Android application for **Virtual University of Pakistan (VU)** students that connects directly to `vulms.vu.edu.pk` to track graded coursework deadlines, verify submissions automatically, monitor fee challans with smart notifications and evening urgent alarms, and provide an authenticated in-app LMS browser—without intermediary servers.

[![Check latest release](https://img.shields.io/badge/Check%20Latest%20Release-View%20Releases-0D2F62?style=for-the-badge)](https://github.com/hanzlarehman404/vu-lms-reminder/releases)
[![Download & install APK](https://img.shields.io/badge/Download%20%26%20Install-APK-00A65A?style=for-the-badge&logo=android)](https://github.com/hanzlarehman404/vu-lms-reminder/releases/latest)

---

## Overview

| Property | Value |
|----------|-------|
| **App Name** | VU LMS Reminder (`com.hanzla.vulmsreminder`) |
| **Min SDK** | 24 (Android 7.0) |
| **Target / Compile SDK** | 36 (Android 16) |
| **Language** | Kotlin 2.2 |
| **UI Framework** | Jetpack Compose Material 3 |
| **Architecture** | MVVM + Repository + Room & Preferences Persistence |
| **Network** | OkHttp 4 + Moshi (HTML/ASP.NET & JSON parsing) |
| **Scheduling & Playback** | AlarmManager (exact) + WorkManager + Foreground Alarm Service |
| **Database** | Room (SQLite) |
| **Build System** | Gradle Kotlin DSL (AGP 9, KSP, Secrets Gradle Plugin) |

---

## Core Features

### Activity Dashboard
- **Live nearest-deadline countdown** with real-time days, hours, minutes, and seconds
- **Segmented views**: Toggle cleanly between **Available Now** and **Upcoming** coursework
- **Instant search**: Filter across course codes and activity titles
- **Category chips**: Filter by **Assignments**, **Quizzes**, **GDBs**, **Practicals**, and informational **Activity** notices
- **Smart reminder boundary**: Only the 4 graded coursework types (`Assignment`, `Quiz`, `GDB`, `Practical`) trigger coursework alarms and routine alerts; noisy calendar items remain excluded

### Authenticated In-App LMS Browser (`VuLmsWebViewActivity`)
- **Fresh session per launch**: Runs an automatic `fetchLoginPage()` → `submitLogin()` handshake before loading the target page
- **Attribute-safe cookie bridge**: Synchronizes `VuLmsCookieJar` (OkHttp) with Android `CookieManager` while preserving `HttpOnly`, `Secure`, domain, path, and expiry metadata
- **Loop protection & recovery**: Limits automatic re-authentication to 1 retry per launch with classified network, TLS, credential, and manual sign-in fallbacks
- **Navigation lockdown**: Restricts embedded browsing to `https://*.vu.edu.pk` hosts; external HTTP/HTTPS links open in the system browser
- **Mobile / Desktop view toggle**: Switch between mobile layout and desktop viewport/User-Agent mode directly from the toolbar
- **Distraction-free viewport**: Compact icon toolbar (**Close**, **Back**, **Forward**, **Refresh**, **Home**, and **Mobile/Desktop toggle**) paired with a 2dp loading progress bar

### Daily Routine Alarms & Urgent Playback
| Routine | Default Time | Behavior |
|---------|--------------|----------|
| **Morning Briefing** | 09:00 | Full LMS sync, completion check, today + tomorrow coursework summary, and due-today / due-tomorrow / daily overdue fee notifications |
| **Mid-Day Check** | 14:00 | Full LMS sync, pending & due-today coursework highlight, and unpaid due-today fee reminder |
| **Evening Reminder** | 21:00 | Full LMS sync + urgent deadline alarms for graded coursework and unpaid fee challans due before midnight |

- **Direct actions on every graded notification**: **Morning Briefing**, **Mid-Day Check**, and individual deadline notifications all include **"Open LMS"** (authenticated WebView) and **"Resync LMS"** buttons
- **Full-screen urgent alarm (`UrgentAlarmActivity`)**: Lock-screen wake UI with pulsing alert badge, live countdown, **OK & Resync Now**, **Open VU LMS / Open Account Book**, **Snooze 15m / 30m**, and **Dismiss**
- **Single-session alarm audio (`AlarmPlaybackService` & `AlarmVolumeController`)**: Looping `STREAM_ALARM` audio and vibration with persisted session ownership, WorkManager volume-recovery watchdog across process restarts, configurable playback timeout, optional mute override, and force-max-volume control
- **Custom ringtone & channel sync**: System tone picker with in-app preview, reset-to-default, mute/vibration toggles, and dynamic `NotificationChannel` updates (API 26+)
- **Permission diagnostics**: Settings checks for `POST_NOTIFICATIONS`, battery optimization exemption, `SCHEDULE_EXACT_ALARM`, and `USE_FULL_SCREEN_INTENT`

### Fee Challans & Account Book
- **Smart status filtering**: **All**, **Pending** *(default)*, **Due Soon**, **Overdue**, and **Paid**
- **Hero countdown & instant portal shortcut**: Displays nearest upcoming unpaid fee countdown plus an always-visible **"Open Account Book"** button (present in both active and cleared states) matching the Dashboard's **Open LMS** styling
- **Integrated fee notifications & evening urgent alarms**:
  - **Due Tomorrow (Unpaid)**: Routine notification alerts during Morning and Evening routines (respecting the Next-Day Routine setting; no loud alarm)
  - **Due Today (Unpaid)**: Morning and Mid-Day notifications, escalating to a full-screen **Urgent Fee Alarm** during Evening Routine when Urgent Alarm is enabled (with 15m/30m fee snooze and automatic paid-status verification)
  - **Overdue (Unpaid)**: **Once-per-calendar-day warning notification only**—never triggers a loud wake-up siren
  - **Auto-clearance**: Paid challans are ignored and immediately cancel any prior fee notification or snoozed alarm upon sync
- **Deep-linked notification routing**:
  - Tapping a fee notification body opens `MainActivity` directly onto the **Fees** tab (cold launch and `singleTop` `onNewIntent`)
  - Tapping **"Open Account Book"** on a fee notification or urgent fee alarm opens `https://vulms.vu.edu.pk/AccountBook/AccountBook.aspx` pre-authenticated inside `VuLmsWebViewActivity`
- **Three payment workflows on every unpaid challan card**:
  1. **Pay via 1Bill**: Copies `100225047 + ChallanNo` with guided steps for Easypaisa, JazzCash, SadaPay, NayaPay, HBL, Meezan, Bank Alfalah, and 1LINK banks
  2. **Print Challan**: Opens the official printable voucher preview (`ChallanPrintPreview.aspx`)
  3. **Pay with Card (Visa / MasterCard)**: Refreshes ASP.NET postback tokens and opens `IPG/Payment.aspx` over verified HTTPS

For a detailed technical breakdown of challan parsing, scheduling rules, and alarm safeguards, see [FEE_CHALLANS_ALARMS_AND_NOTIFICATIONS.md](FEE_CHALLANS_ALARMS_AND_NOTIFICATIONS.md).

### Student Portal & Offline E-Card
- **Academic profile**: Student ID, Name, Study Program, CGPA, Effective CGPA, Credits Earned/Exempted, and Current Semester (`CourseSelectionClosed.aspx`)
- **Enrolled subjects**: Parsed from `ProgressTimeline.aspx` and merged with calendar-derived courses
- **Offline Student E-Card PDF**: Fetches `PrintStudentECard.aspx`, verifies `%PDF-` magic bytes (rejecting login redirects), caches locally as `<ROLL_NO>.pdf`, and shares/opens via `FileProvider`
- **Quick portal shortcuts**: Direct access to VU Support System and VU Webmail

### Live Announcements, Updates & In-App Documentation
- **Remote notices**: Fetches `notifications.json` from the repository's `notifications` branch on launch and every 5 minutes while foregrounded (`RemoteNotificationScheduler` + `RemoteNotificationSyncWorker`), with offline cached fallback
- **Dashboard banner & popups**: Scrolling announcement banner and configurable popups (`once_per_day`, `once_per_id`, `interval`, `always`)
- **In-app update check**: Compares `BuildConfig.VERSION_CODE` against GitHub release metadata with full unclipped release name presentation and SHA-256 verification
- **Built-in Docs viewer**: Settings → **View Documentation & Details** renders live GitHub `README.md` markdown with an offline guide fallback

---

## Security & Privacy

| Control | Implementation |
|---------|----------------|
| **Transport Security** | `android:usesCleartextTraffic="false"` + `network_security_config.xml` enforcing HTTPS globally |
| **TLS Trust** | System CAs plus bundled Sectigo Root R46 (`sectigo_root_r46.pem`) for `*.vu.edu.pk` compatibility on older Android trust stores |
| **Local Credential Storage** | Stored strictly on-device in `SharedPreferences` (`vu_lms_app_prefs.xml`), excluded from Android cloud backups (`backup_rules.xml`) and device transfers (`data_extraction_rules.xml`) |
| **APK Integrity Check** | Verifies installed signing certificate SHA-256 against release metadata on sign-in and update checks |
| **Zero Tracking** | No third-party analytics, crashlytics, ads, or server-side credential relays |
| **Scoped Permissions** | Only permissions required for LMS sync, notifications, exact alarms, foreground alarm playback, and offline E-Card sharing |

---

## Architecture

```
┌──────────────────────────────────────────────────────────────────────┐
│                         Presentation Layer                           │
│  MainActivity (5-Tab Scaffold + Intent Tab Routing)                  │
│  MainViewModel (StateFlow) • Compose Screens • UrgentAlarmActivity   │
│  VuLmsWebViewActivity (Authenticated Browser + Mobile/Desktop Mode)  │
├──────────────────────────────────────────────────────────────────────┤
│                          Repository Layer                            │
│  VuLmsRepository (Auth, Calendar/ToDo/Challan/Profile Sync, State)   │
├──────────────────────────────────────────────────────────────────────┤
│  ┌────────────────┐  ┌──────────────────┐  ┌──────────────────────┐  │
│  │ Local Storage  │  │ Network & Auth   │  │ Alarms & Playback    │  │
│  │ Room (Activity │  │ VuLmsNetwork     │  │ AlarmScheduler       │  │
│  │   Entity/Dao)  │  │   Service        │  │ AlarmBroadcastRx     │  │
│  │ Preferences    │  │ VuLmsCookieJar   │  │ FeeReminderEvaluator │  │
│  │   Manager      │  │   (WebView Sync) │  │ AlarmPlaybackService │  │
│  └────────────────┘  └──────────────────┘  │ AlarmVolumeController│  │
│                                            │ WorkManager Watchdog │  │
│                                            └──────────────────────┘  │
└──────────────────────────────────────────────────────────────────────┘
```

### Key Components

| Component | Responsibility |
|-----------|----------------|
| `VuLmsRepository` | Orchestrates login, LMS sync (calendar → ToDo auto-completion → Account Book challans → subjects → profile → avatar → E-Card), and alarm rescheduling |
| `VuLmsNetworkService` | Performs ASP.NET form authentication, parses HTML tables/JSON via Moshi, fetches GitHub update & announcement feeds |
| `VuLmsCookieJar` | Manages persistent session cookies and synchronizes `HttpOnly`/`Secure` attributes with Android `CookieManager` |
| `FeeReminderEvaluator` | Evaluates synced unpaid `ChallanEntity` deadlines across Morning, Mid-Day, and Evening routines and enforces daily overdue throttling |
| `NotificationHelper` | Builds routine briefings, coursework alerts (`Open LMS`), and fee notifications (`Open Account Book` + `Fees` tab deep-link) |
| `AlarmScheduler` | Schedules exact daily routines, coursework deadline alarms, and fee-aware snooze alarms (`ACTION_FEE_ALARM`) |
| `AlarmPlaybackService` | Runs a single-session foreground `mediaPlayback` alarm engine with `AlarmVolumeController` checkpointing and WorkManager watchdog recovery |
| `PreferencesManager` | Persists local credentials (backup-excluded), cached challans/profile/subjects, routine schedules, volume session state, and daily overdue flags |

---

## Project Structure

```
vu-lms-reminder/
├── app/
│   ├── build.gradle.kts                  # minSdk 24, targetSdk 36, Compose, Room, KSP, Secrets
│   ├── proguard-rules.pro
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml       # Permissions, singleTop MainActivity, Service, Receivers
│       │   ├── java/com/example/
│       │   │   ├── VuLmsApp.kt           # Application setup, Coil ImageLoader, boot initialization
│       │   │   ├── MainActivity.kt       # 5-tab Material 3 Scaffold, deep-link tab routing, dialogs
│       │   │   ├── data/
│       │   │   │   ├── local/            # AppDatabase, ActivityDao, PreferencesManager
│       │   │   │   ├── model/            # ActivityEntity, ChallanEntity, StudentProfile, etc.
│       │   │   │   ├── remote/           # VuLmsNetworkService, VuLmsCookieJar, parsers
│       │   │   │   └── repository/       # VuLmsRepository
│       │   │   ├── receiver/             # AlarmScheduler, AlarmBroadcastReceiver, NotificationHelper,
│       │   │   │                         # AlarmPlaybackService, UrgentAlarmActivity, Workers
│       │   │   ├── telemetry/            # Opt-in anonymous install check (no PII)
│       │   │   └── ui/
│       │   │       ├── components/       # CountdownTimerCard, UpdateDialog, AppDocsDialog, Banners
│       │   │       ├── screens/          # Dashboard, Calendar, AccountBook, StudentPortal,
│       │   │       │                     # Settings, Login, VuLmsWebViewActivity
│       │   │       ├── theme/            # Material 3 Color, Typography, Theme (System/Light/Dark)
│       │   │       └── viewmodel/        # MainViewModel
│       │   └── res/
│       │       ├── xml/                  # network_security_config, backup_rules, file_paths
│       │       ├── values/               # strings, colors, themes
│       │       ├── drawable/             # Vector icons (VU logo, notification bell)
│       │       ├── mipmap-*/             # Adaptive app icons
│       │       └── raw/                  # sectigo_root_r46.pem
│       └── test/                         # JVM unit + Robolectric Compose UI test suite
├── gradle/libs.versions.toml             # Centralized dependency & plugin catalog
├── build.gradle.kts                      # Root Gradle Kotlin DSL build configuration
├── settings.gradle.kts
├── .env.example                          # Environment variable template for Secrets plugin
├── FEE_CHALLANS_ALARMS_AND_NOTIFICATIONS.md
└── README.md
```

---

## Building from Source

### Prerequisites
- **Android Studio** Ladybug or newer
- **JDK 21** (Temurin / OpenJDK)
- **Android SDK Platform 36** (`compileSdk 36`, `minSdk 24`, `targetSdk 36`)

### Commands
```bash
git clone https://github.com/hanzlarehman404/vu-lms-reminder.git
cd vu-lms-reminder

# Build debug APK
./gradlew assembleDebug

# Run all JVM unit & Robolectric Compose UI tests
./gradlew :app:testDebugUnitTest
```

> **Note:** In containerized environments where the Gradle wrapper is omitted or restricted, invoke `gradle` directly instead of `./gradlew`.

### Configuration
Copy `.env.example` to `.env` for local environment configuration:

```bash
cp .env.example .env
```

Release builds read signing credentials via environment variables (`KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD`, key alias `upload`). Never commit `.env`, keystores, or signing credentials to version control.

---

## Contributing

1. **Branch from `dev`** for new features or bug fixes.
2. **Follow Kotlin & Compose conventions**, keeping state unidirectional (`ViewModel` + `StateFlow`) and tests self-contained.
3. **Verify tests**: Ensure `./gradlew :app:testDebugUnitTest` passes before opening a pull request.
4. **Use clear commit messages** (`feat:`, `fix:`, `docs:`, `refactor:`).
5. **Security**: Never commit `.env`, private keys, or student credentials.

---

## License

Released under the **MIT License**:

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

- The application communicates directly with `vulms.vu.edu.pk` using your own student session. Portal markup or endpoint changes on VU LMS may affect parsing or sync behavior.
- Login credentials remain strictly on your device in backup-excluded app preferences; the developer has **zero access** to your account data.
- Always verify critical submission deadlines and fee payment clearances directly on the official VU LMS portal. Use at your own risk.

---

## Contact

- **Developer**: [Hanzla Rehman](https://github.com/hanzlarehman404)
- **Repository**: [github.com/hanzlarehman404/vu-lms-reminder](https://github.com/hanzlarehman404/vu-lms-reminder)
- **Issues**: [GitHub Issues](https://github.com/hanzlarehman404/vu-lms-reminder/issues) (or in-app via **Settings → Developer & Support → Report an Issue**)
