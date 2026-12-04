# `notifications.json` Complete Reference & Safe-Editing Guide

The app fetches this file from your **`notifications`** branch:
- **GitHub Edit URL:** `https://github.com/hanzlarehman404/vu-lms-reminder/blob/notifications/notifications.json`
- **Raw Feed URL Used by App:** `https://raw.githubusercontent.com/hanzlarehman404/vu-lms-reminder/notifications/notifications.json`

### Refresh Schedule
- **Every Time App Opens / Returns to Foreground (`ON_START`)**: Fetches `notifications.json` immediately so banners, popups, and notification-bar alerts stay current.
- **Every 5 Minutes**: Runs an active foreground refresh loop every 5 minutes while the app is open, plus a self-rescheduling 5-minute background `WorkManager` job (`NetworkType.CONNECTED`) that posts enabled **Phone Status Bar Notifications** even when the app is closed.
- **Manual Check in Settings**: **Settings → What's Upcoming & Announcements** fetches `notifications.json` live on demand.

> **Important JSON Rule:** Standard `.json` files **cannot** contain `//` comments or trailing commas `,`. Always use this guide as your reference and keep `notifications.json` strictly valid JSON so parsing never breaks.

---

## 1. Top-Level Structure

Every `notifications.json` file must be a JSON object with a `"notifications"` array:

```json
{
  "notifications": [
    {
      "id": "unique-id-here",
      "active": true
    }
  ]
}
```

To temporarily turn off all notices without breaking the app, set `"active": false` on items or use an empty array:

```json
{
  "notifications": []
}
```

---

## 2. All Allowed Fields & Inputs

| Field | Type | Default | Allowed Values / Rules |
| --- | --- | --- | --- |
| `"id"` | `String` | `""` *(Required)* | Unique ID per announcement (e.g., `"2026-11-16-v21"`). Tracks popup & notification-bar cooldowns. Changing `id` treats it as a brand-new notice. **If blank, the item is ignored.** |
| `"active"` | `Boolean` | `true` | `true` to enable, `false` to hide immediately from banner, popup, status bar, and Settings list. |
| `"showBanner"` | `Boolean` | `true` | `true` shows the item in the persistent moving Home screen marquee banner. `false` hides it from the moving banner. |
| `"showPopup"` | `Boolean` | `true` | `true` triggers the automatic popup dialog inside the app. `false` prevents the automatic popup. |
| `"showNotificationBar"` | `Boolean` | `false` | `true` posts this announcement into the **phone status bar notification tray** (checked on app open and every 5 minutes by the background job). |
| `"popupFrequency"` | `String` | `"once_per_day"` | `"once_per_day"` *(shows once per local calendar day)*, `"once_per_id"` *(shows only once ever for that `id`)*, or `"always"` *(shows every app launch)*. |
| `"notificationBarFrequency"` | `String` | `"once_per_id"` | Controls how often the phone status-bar notification fires: `"once_per_id"` *(once when first detected)*, `"once_per_day"` *(once per calendar day)*, `"interval"` *(every `notificationBarCooldownMinutes` minutes)*, or `"always"` *(every refresh check)*. |
| `"notificationBarCooldownMinutes"` | `Integer` | `60` | Minimum minutes between status-bar alerts for the same `id` when `"notificationBarFrequency": "interval"` (minimum `1`). |
| `"priority"` | `Integer` | `0` | Higher numbers appear first (`100` > `50` > `0`). Highest priority controls the main banner color/badge and wins the popup slot. |
| `"severity"` | `String` | `"info"` | Controls theme color, icon, emoji, and default badge: `"info"`, `"major_update"`, `"warning"`, or `"critical"`. |
| `"badge"` | `String` | `""` | Custom pill label (automatically uppercased, e.g., `"COMING SOON"`, `"EXAM ALERT"`). Leave `""` to use the severity default. |
| `"title"` | `String` | `""` | Bold headline in the popup dialog, phone notification tray, and Settings list. *(At least one of `title`, `message`, or `bannerText` must be non-empty.)* |
| `"bannerText"` | `String` | `""` | Optional single-line ticker text specifically for the moving Home banner. If blank `""`, the app uses `"<title> — <message>"`. |
| `"message"` | `String` | `""` | Main body text displayed in the popup dialog, phone notification bar (`BigTextStyle`), and **What's Upcoming** sheet. |
| `"highlights"` | `Array<String>` | `[]` | Optional bullet-point strings displayed with checkmarks inside the popup card and as bullet lines in the expandable status-bar notification. Use `[]` if not needed. |
| `"actionLabel"` | `String` | `""` | Button text when `"actionUrl"` is provided (defaults to `"Learn More"` / `"Open Link"` if blank). |
| `"actionUrl"` | `String` | `""` | Full `"https://..."` link opened in the user's browser from the popup button or notification action. Leave `""` to omit the CTA button. |
| `"startsAt"` | `String` | `""` | Optional UTC start date/time. Item stays hidden until this time. Leave `""` to start immediately. |
| `"expiresAt"` | `String` | `""` | Optional UTC end date/time. Item stops showing automatically after this time. Leave `""` for no expiration. |
| `"minVersionCode"` | `Integer` or `null` | `null` | Optional minimum app `versionCode` (e.g., `2`). Hidden on older versions. Use `null` for all versions. |
| `"maxVersionCode"` | `Integer` or `null` | `null` | Optional maximum app `versionCode`. Hidden once a student updates above this `versionCode`. Use `null` for all versions. |

---

## 3. Severity Styles & Default Badges

| `"severity"` Value | Color Accent | Icon / Tray Emoji | Default `"badge"` (when `""`) | Best Used For |
| --- | --- | --- | --- | --- |
| `"major_update"` | Emerald Green | Rocket (`🚀`) | `UPCOMING` | Upcoming major app releases, feature previews |
| `"info"` | Electric Cyan | Sparkle (`📢`) | `NOTICE` | General tips, routine reminders, community links |
| `"warning"` | Warm Amber | Warning (`⚠️`) | `ADVISORY` | LMS maintenance windows, exam/date-sheet warnings |
| `"critical"` | Coral Red | Megaphone (`🚨`) | `URGENT` | Critical VU LMS outages, urgent bug fixes |

---

## 4. Accepted Date & Time Formats (`"startsAt"` & `"expiresAt"`)

All dates are evaluated safely in **UTC** (compatible with Android 7.0+):

| Format | Example | Behavior |
| --- | --- | --- |
| `YYYY-MM-DD` *(Easiest)* | `"2026-11-25"` | For `startsAt`: begins `00:00:00Z`. For `expiresAt`: stays active all day until `23:59:59Z`. |
| `YYYY-MM-DDTHH:MM:SSZ` | `"2026-11-25T18:30:00Z"` | Exact UTC ISO-8601 timestamp. |
| `YYYY-MM-DDTHH:MM:SS.SSSZ` | `"2026-11-25T18:30:00.000Z"` | ISO-8601 with milliseconds. |
| `YYYY-MM-DDTHH:MMZ` | `"2026-11-25T18:30Z"` | ISO-8601 without seconds. |
| `YYYY-MM-DD HH:MM:SS` | `"2026-11-25 18:30:00"` | Space-separated UTC datetime. |
| `""` *(Empty String)* | `""` | No start or end limit. |

---

## 5. Copy-Paste Recipes

### A. Phone Notification Bar Alert Only (Picked Up by 5-Minute Job & App Open)
```json
{
  "notifications": [
    {
      "id": "2026-11-16-push-urgent",
      "active": true,
      "showBanner": false,
      "showPopup": false,
      "showNotificationBar": true,
      "notificationBarFrequency": "once_per_id",
      "priority": 100,
      "severity": "critical",
      "badge": "URGENT",
      "title": "VU LMS Sync Fix Released",
      "message": "Tap to open the app or download the latest patch on GitHub.",
      "highlights": [
        "Fixes login session timeouts",
        "Improves Student E-Card PDF download"
      ],
      "actionLabel": "Download Release",
      "actionUrl": "https://github.com/hanzlarehman404/vu-lms-reminder/releases",
      "expiresAt": "2026-11-20"
    }
  ]
}
```

### B. Phone Notification Bar Repeating Every 3 Hours (`interval`)
```json
{
  "notifications": [
    {
      "id": "2026-11-16-datesheet-push",
      "active": true,
      "showBanner": true,
      "showPopup": true,
      "showNotificationBar": true,
      "popupFrequency": "once_per_day",
      "notificationBarFrequency": "interval",
      "notificationBarCooldownMinutes": 180,
      "priority": 90,
      "severity": "warning",
      "badge": "DATE SHEET",
      "title": "Date Sheet Portal Closing Soon!",
      "bannerText": "VU Date Sheet portal closes tomorrow — reserve your exam center seats!",
      "message": "Visit datesheet.vu.edu.pk before seats fill up at your campus.",
      "actionLabel": "Open Date Sheet",
      "actionUrl": "https://datesheet.vu.edu.pk",
      "expiresAt": "2026-11-18"
    }
  ]
}
```

### C. Moving Banner Only (Persistent Ticker, No Popup, No Notification Bar)
```json
{
  "notifications": [
    {
      "id": "2026-11-16-lms-maintenance",
      "active": true,
      "showBanner": true,
      "showPopup": false,
      "showNotificationBar": false,
      "priority": 90,
      "severity": "warning",
      "badge": "LMS NOTICE",
      "title": "VU LMS Scheduled Maintenance",
      "bannerText": "VU LMS may be slow tonight 11:00 PM – 1:00 AM PKT due to server maintenance.",
      "message": "If syncing fails during this maintenance window, wait until 1:00 AM PKT and tap Sync Now.",
      "highlights": [],
      "actionLabel": "",
      "actionUrl": "",
      "startsAt": "2026-11-16",
      "expiresAt": "2026-11-17"
    }
  ]
}
```

### D. Different Items for Moving Banner, Popup & Notification Bar Simultaneously
```json
{
  "notifications": [
    {
      "id": "banner-major-v21",
      "active": true,
      "showBanner": true,
      "showPopup": false,
      "showNotificationBar": false,
      "priority": 100,
      "severity": "major_update",
      "badge": "COMING SOON",
      "title": "Version 2.1 Preview",
      "bannerText": "Major Update v2.1 coming soon with Date Sheet Reminders & faster sync!",
      "message": "Stay tuned in Settings -> What's Upcoming for release details.",
      "expiresAt": "2026-11-30",
      "maxVersionCode": 2
    },
    {
      "id": "push-and-popup-quiz-night",
      "active": true,
      "showBanner": false,
      "showPopup": true,
      "showNotificationBar": true,
      "popupFrequency": "once_per_day",
      "notificationBarFrequency": "once_per_day",
      "priority": 90,
      "severity": "critical",
      "badge": "QUIZ ALERT",
      "title": "Midterm Quiz Deadlines Tonight",
      "message": "Double-check your Pending filter before 11:59 PM so no quiz is missed.",
      "expiresAt": "2026-11-18"
    }
  ]
}
```

---

## 6. Quick Checklist Before Committing to GitHub

1. Keep the outer `{ "notifications": [ ... ] }` wrapper intact.
2. Give every new announcement a fresh `"id"` if you want `once_per_id` popups or status-bar alerts to trigger again.
3. No comments (`//` or `/* */`) and no trailing commas after the last property or array item.
4. Set `"active": false` instead of deleting an item if you want to keep it ready for reuse later.
5. Check your changes inside the app immediately using **Settings → What's Upcoming & Announcements**.
