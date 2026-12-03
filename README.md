# 🎓 VU LMS Reminder & Academic Companion

[![Android Build APK](https://github.com/hanzlarehman404/vu-lms-reminder/actions/workflows/build_apk.yaml/badge.svg)](https://github.com/hanzlarehman404/vu-lms-reminder/actions/workflows/build_apk.yaml)
[![Release](https://img.shields.io/badge/Release-v2.0.0-0D2F62.svg)](https://github.com/hanzlarehman404/vu-lms-reminder/releases)
[![Platform](https://img.shields.io/badge/Platform-Android%207.0%2B%20(API%2024%2B)-00A65A.svg)](https://android.com)
[![Stack](https://img.shields.io/badge/Kotlin-Jetpack%20Compose%20M3-36A3F7.svg)](https://developer.android.com/compose)
[![License](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

**VU LMS Reminder** is an open-source, privacy-first Android app built for students of the **Virtual University of Pakistan (VU)** (**v2.0.0**).

Instead of relying on manual browser checks or risking missed submissions, the app connects **directly from your phone to `vulms.vu.edu.pk`**—with zero middleman servers—to track true deadlines, verify completed work automatically, wake you before submissions close, manage fee challans, store your official Student E-Card offline, and open any LMS page **already signed in**.

---

## 🎯 Why This App Exists (The Core Idea)

Virtual University coursework moves fast across multiple courses—Assignments, Quizzes, GDBs, Practicals, and semester Fee Challans—each with strict closing times:

- **No Middleman Servers**: Your Student ID and password stay strictly on your device (excluded from cloud backups) and talk directly to `vulms.vu.edu.pk` over HTTPS.
- **Zero False Deadlines**: VU's calendar API marks end dates exclusively (an assignment ending `"2026,11,06"` closes at midnight entering Nov 6, meaning the real deadline is **Nov 5 at 11:59 PM**). The app corrects this automatically.
- **Auto-Verified Completion**: Every sync checks your live VU ToDo list and paid challans so finished coursework disappears from pending alarms without manual busywork.
- **One-Tap Authenticated LMS Browser**: Clicking **Open LMS** anywhere—on a task card, countdown banner, urgent alarm, or status-bar notification—launches an in-app browser with a fresh authenticated VU LMS session ready to submit.

---

## 📌 Table of Contents
1. [Core Capabilities](#-core-capabilities)
2. [Authenticated In-App VU LMS Browser](#-authenticated-in-app-vu-lms-browser)
3. [Smart Categories, Cutoffs & Pending Counts](#-smart-categories-cutoffs--pending-counts)
4. [Daily Routine Alarms & Custom Notifications](#-daily-routine-alarms--custom-notifications)
5. [Fee Challans & Account Book](#-fee-challans--account-book)
6. [Student Portal & Offline E-Card](#-student-portal--offline-e-card)
7. [Live Announcements & In-App Documentation](#-live-announcements--in-app-documentation)
8. [Security, Privacy & Developer Verification](#-security-privacy--developer-verification)
9. [Architecture Overview](#-architecture-overview)
10. [Building & Testing from Source](#-building--testing-from-source)
11. [Developer, Issues & Contributions](#-developer-issues--contributions)

---

## 🌟 Core Capabilities

| Area | What It Does for You |
| :--- | :--- |
| **📋 Activity Dashboard** | Personalized greeting (`Hi <Student Name>,`), live **Nearest Deadline** countdown card, segmented **Available Now** vs **Upcoming** tabs, full-width course/title search, and smart category chips. |
| **🌐 Built-In Logged-In LMS** | Opens VU LMS pages directly inside an authenticated, full-viewport in-app browser from any **Open LMS** / **Open VU LMS** button or notification action. |
| **⏰ Reliable Daily Routines** | Scheduled **Morning Briefing (`09:00 AM`)**, **Mid-Day Check (`02:00 PM`)**, and **Evening Last Reminder (`09:00 PM`)** plus full-screen wake-up alarms for urgent same-day deadlines. |
| **💳 Fee & Account Book** | Tracks all semester challans (**All**, **Pending**, **Due Soon**, **Overdue**, **Paid**) with **1Bill** voucher copy & instructions, **Print Challan** preview, and in-app **Visa / MasterCard** checkout. |
| **🆔 Student Portal & E-Card** | Displays CGPA, Effective CGPA, Credits Earned, Enrolled Subjects, and saves your official **Student E-Card PDF** permanently offline by roll number (`<ROLL_NO>.pdf`). |
| **📣 Live Notices & Docs** | Refreshes announcements from GitHub on every app launch (with offline cache fallback) and renders live project documentation directly inside Settings. |
| **🎨 Adaptive M3 Design** | Clean **Material Design 3** interface with **System**, **VU Light**, and **VU Dark** theme support and edge-to-edge layout handling. |

---

## 🌐 Authenticated In-App VU LMS Browser

Every **Open LMS** and **Open VU LMS** entry point across the Dashboard, Urgent Alarm screen, and deadline notifications launches **`VuLmsWebViewActivity`**:

- **Fresh Session Every Open**: Runs a clean `fetchLoginPage()` → `submitLogin()` handshake before opening your target VU URL so you land directly inside your course or activity without retyping credentials.
- **Attribute-Safe Cookie Sync**: Shares session tokens cleanly between OkHttp (`VuLmsCookieJar`) and Android `CookieManager` across page loads and lifecycle transitions while preserving `HttpOnly`, `Secure`, domain, path, and expiry metadata.
- **Maximum Screen Viewport**: Compact icon-only top bar (`Close`, `Back`, `Forward`, `Refresh`, `Home`, `Open in External Browser`) plus a thin `2dp` loading bar gives full room to VU LMS pages.
- **Loop & Error Protection**:
  - Caps automatic `LMS_LP.aspx` re-authentication at **1 attempt per launch** to prevent redirect loops, offering manual sign-in fallback if needed.
  - Clearly distinguishes offline/network errors from invalid credentials and TLS failures so connectivity drops are never misreported as bad passwords.
  - Strictly allows only trusted HTTPS `*.vu.edu.pk` destinations inside the authenticated WebView (external links open safely in your device browser; `file://`, `content://`, and `javascript:` schemes are blocked), with graceful Chromium renderer crash recovery.

---

## ⏳ Smart Categories, Cutoffs & Pending Counts

### 1. Exclusive Cutoff Adjustment
In VU's raw FullCalendar JSON feed:
```json
{
  "title": "CS301: Assignment# 1",
  "start": "2026,10,29",
  "end": "2026,11,06"
}
```
`"end": "2026,11,06"` indicates midnight at the start of November 6—so actual submission closes on **November 5 at 11:59:59 PM**. VU LMS Reminder automatically adjusts exclusive cutoffs back by 1 day so countdown timers and urgent alarms match reality.

### 2. Category Filtering & Noise-Free Reminders
The Dashboard filter row organizes items into:
- **`All`** · **`Assignments`** · **`Quizzes`** · **`GDBs`** · **`Practicals`** · **`Activity`**

Items in **`Activity`** (such as Date Sheet notices or other calendar entries outside the 4 trackable coursework types) remain visible in Dashboard lists and counts, while **all automatic notifications, briefings, and deadline alarms are disabled for them** so you never receive false reminders for informational items whose completion status cannot be auto-detected.

> ⚠️ **Single-Session Note**: VU LMS allows only one active login session per student at a time. Running a background or manual sync (including **Auto-Sync on App Launch**) may sign out an older desktop browser tab.

---

## 🔔 Daily Routine Alarms & Custom Notifications

Coordinated via `AlarmManager` with automatic restoration on device reboot (`BootReceiver`):

| Routine | Default Time | Purpose | Quick Actions |
| :--- | :--- | :--- | :--- |
| **☀️ Morning Briefing** | `09:00 AM` | Auto-syncs LMS, verifies finished tasks, and summarizes today's & tomorrow's coursework. | `Open App`, `Resync LMS` |
| **🌤️ Mid-Day Check** | `02:00 PM` | Mid-day check-in highlighting pending and due-today tasks. | `Open App`, `Resync LMS` |
| **🌙 Evening Reminder** | `09:00 PM` | Syncs LMS and fires urgent deadline alerts/alarms for items due before midnight. | `Open LMS`, `Resync LMS` |

### Visual Identity & Audio Controls
- **Custom VU + Bell Status Icon**: Monochrome `#FFFFFF` vector icon (`ic_notification_vu_bell`) dynamically tinted **Info Cyan (`#36A3F7`)** for routine alerts and **Danger Red (`#F4516C`)** when deadlines are due today.
- **Full-Screen Urgent Alarm (`UrgentAlarmActivity`)**: Wakes the lock screen with looping alarm audio and vibration, offering **OK & Resync Now**, **Open VU LMS** (opens the logged-in in-app browser), **Snooze 15m / 30m**, and a centered **Dismiss** button.
- **Ringtone Picker & Channels**: Pick any Android notification sound with inline **Preview / Stop**, **Reset to Default**, and silent vibration mode—automatically rotating Android 8.0+ channels so changes take effect immediately.
- **Reliability Diagnostics**: Settings displays live `Allowed` / `Allow` rows with shortcuts for **Battery Optimization**, **Auto-Run**, **Exact Alarms (`SCHEDULE_EXACT_ALARM`)**, and **Full-Screen Intents (`USE_FULL_SCREEN_INTENT`)**.

---

## 💳 Fee Challans & Account Book

The **Fees** tab (`AccountBookScreen`) keeps financial dues cleanly organized:

- **Filter Pills**: **`All`** first, **`Pending`** selected by default, followed by **`Due Soon`**, **`Overdue`**, and **`Paid`**.
- **Clear Status Badges**: Shows **`Status: Unpaid`** or **`Paid: <Date>`** alongside challan numbers (`🧾 #<ChallanNo>`), payable amounts (`PKR`), and countdown urgency.
- **Three Action Paths** (pill buttons with distinct icons & calm, accessible contrast):
  - **Pay via 1Bill**: Copies the `100225047 + ChallanNo` voucher number with step-by-step banking instructions for Easypaisa, JazzCash, SadaPay, NayaPay, HBL, Meezan, Bank Alfalah, and all 1BILL banks.
  - **Print Challan**: Previews and shares or opens your printable VU challan voucher.
  - **Pay with Card (Visa / MasterCard)**: Refreshes session tokens and opens the **VU Card Payment** checkout view with strict SSL checking and an **Open in Browser** handoff once the gateway settles.

---

## 🆔 Student Portal & Offline E-Card

The **Student** tab (`StudentPortalScreen`) gives an always-accessible academic snapshot:

- **Academic Profile**: Student ID, Full Name, Study Program, CGPA, Effective CGPA, Credits Earned, and Current Semester (`CourseSelectionClosed.aspx`).
- **Enrolled Courses**: Active semester subject list (`ProgressTimeline.aspx`).
- **Permanent Offline Student E-Card PDF**: Downloads from `PrintStudentECard.aspx`, validates the `%PDF-` signature (automatically rejecting expired HTML login responses), and stores `<ROLL_NO>.pdf` locally for offline viewing and sharing via `FileProvider`.
- **Direct VU Quick Links**: One-tap access to **VU Support System** and **VU Webmail**.

---

## 📣 Live Announcements & In-App Documentation

- **Launch-Time GitHub Sync**: Fetches `notifications.json` from the `notifications` branch on **every app launch** (bypassing HTTP caches) plus foreground/5-minute `WorkManager` background checks (`RemoteNotificationSyncWorker`), falling back gracefully to cached notices when offline.
- **Dashboard Notice Banner & Popups**: Persistent scrolling banner on Home, configurable announcement popups (`once_per_day`, `once_per_id`, `interval`, `always`), and **What's Upcoming & Announcements** in Settings.
- **Live Docs in Settings**: **View Documentation & Details** fetches the latest `README.md` directly from GitHub with a built-in offline guide fallback.

---

## 🛡️ Security, Privacy & Developer Verification

- **HTTPS-Only Network Policy**: `android:usesCleartextTraffic="false"` and `network_security_config.xml` block unencrypted HTTP traffic globally.
- **Standard TLS & Scoped Root Compatibility**: Uses standard Android/OkHttp TLS chain and hostname verification while keeping `<certificates src="system" />` enabled across all domains and adding the **Sectigo Public Server Authentication Root R46** anchor strictly for `vu.edu.pk` on Android 12 devices.
- **Backup & Transfer Exclusion**: Credential preferences (`vu_lms_app_prefs.xml`) are excluded from Android cloud backups (`backup_rules.xml`) and device-to-device transfers (`data_extraction_rules.xml`).
- **APK Signing Verification & Updates**: Compares the installed APK's signing certificate SHA-256 against `update.json` on sign-in and update checks:
  ```
  27:AD:82:EF:6C:AA:E3:B7:0D:2C:A3:D9:F8:45:E2:9B:AA:04:C0:A4:5D:2A:EE:F7:AC:ED:64:24:6B:0F:99:74
  ```

---

## 🏗️ Architecture Overview

```
Android App (Kotlin • Jetpack Compose Material 3)
      │
      ├── Presentation Layer (StateFlow • ViewModels)
      │     ├── DashboardScreen (Activities, Countdown, Moving Notice Banner)
      │     ├── AccountBookScreen (Challans, 1Bill Modal, Card Checkout WebView)
      │     ├── StudentPortalScreen (Academic Profile, Courses, Offline E-Card PDF)
      │     ├── SettingsScreen (Alarms, Ringtones, Permissions, Themes, Updates)
      │     └── VuLmsWebViewActivity (Authenticated In-App VU LMS Browser)
      │
      ├── Data & Sync Layer
      │     ├── VuLmsRepository
      │     ├── Room SQLite Database + PreferencesManager (Backup-Excluded)
      │     └── VuLmsNetworkService + VuLmsCookieJar ↔ Android CookieManager
      │           ├── [HTTPS] https://vulms.vu.edu.pk (Portal, ToDo, Fees, E-Card)
      │           └── [HTTPS] GitHub Feeds (update.json, README.md, notifications.json)
      │
      └── Scheduling & Alert Layer
            ├── AlarmManager (Morning, Mid-Day, Evening, Exact Deadline Alarms)
            ├── WorkManager (RemoteNotificationSyncWorker)
            └── NotificationHelper + UrgentAlarmActivity (Trackable Coursework Only)
```

---

## 💻 Building & Testing from Source

### Prerequisites
- Android Studio Ladybug / Meerkat or newer
- **JDK 21**
- Android SDK Platform **36** (`minSdk` **24**, `targetSdk` **36**)

### Commands
```bash
# Clone the repository
git clone https://github.com/hanzlarehman404/vu-lms-reminder.git
cd vu-lms-reminder

# Build debug APK
gradle assembleDebug

# Run JVM unit & Robolectric Compose UI tests
gradle :app:testDebugUnitTest
```
- Automated CI builds run via `.github/workflows/build_apk.yaml` on `dev` pushes/PRs and manual triggers, publishing `vu-lms-reminder-app-v2.0.0.apk` to GitHub Releases.

---

## 👨‍💻 Developer, Issues & Contributions

- **Lead Developer**: [Hanzla Rehman](https://github.com/hanzlarehman404)
- **Repository**: [github.com/hanzlarehman404/vu-lms-reminder](https://github.com/hanzlarehman404/vu-lms-reminder)
- **Issues & Feature Requests**: [GitHub Issues](https://github.com/hanzlarehman404/vu-lms-reminder/issues) (also accessible in-app via **Settings → Developer & Support → Report an Issue**)

Contributions, bug reports, and pull requests are welcome!

---
*Disclaimer: This is an independent, open-source student utility and is not officially affiliated with or endorsed by the Virtual University of Pakistan.*
