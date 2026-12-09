# Nuvia for Android

**Nuvia** is an early native Android notification companion built with Kotlin and Jetpack Compose. The first foundation includes a modern dark dashboard, a notification inbox, per-app selection, permission setup, an in-app Dynamic Island preview, a floating overlay preview, and a notification replacement service.

> Project version: 0.1.14.

Project status: GitHub Actions builds and tests the debug APK on pushes to main, and builds signed release APKs for version-matched published GitHub Releases. Device-level behaviour still needs verification on the target Android/HyperOS phone.

## Open the project

1. Extract this folder on a computer with Android Studio installed.
2. Open the `Nuvia` folder in Android Studio.
3. Use JDK 17 or newer and Android SDK Platform 37.2.
4. Install Gradle 9.6.0. This source archive includes the wrapper properties but omits the generated wrapper JAR and launch scripts; after installing Gradle, run `gradle wrapper --gradle-version 9.6.0` from the project root.
5. Sync the project, then run the `app` configuration on an Android 8.0+ device.

The project targets Android 16 (API 36) and supports Android 8.0 (API 26) and later.

## Per-app Android shade grouping (0.1.14)

Nuvia's quiet mirror notifications now use a separate Android notification group for each source app. Each group summary uses the source app's name and launcher icon, and lists only that app's active mirrored alerts. This prevents unrelated mirrored apps from being auto-grouped into one mixed Nuvia summary.

Android still attributes these mirror notifications to Nuvia as the technical posting application. Nuvia cannot change that publisher identity or replace the system shade on a non-privileged Android installation.

## Nuvia notification centre (0.1.13)

The **Notifications** tab is Nuvia's in-app notification centre. It captures supported third-party alerts, displays each item with the originating app's installed icon, and separates currently active notifications from earlier items.

- Filter the notification list by source app.
- Tap a notification to use its original content PendingIntent when still available; otherwise Nuvia opens the source app.
- The listener reconciles its stored active list against Android's active notifications when the listener reconnects.
- Removing a source notification or dismissing its Nuvia shade mirror marks the matching item as earlier in Nuvia's centre.
- Clearing the centre also clears Nuvia's in-memory content-action references.

**Android platform boundary:** a regular third-party app cannot replace or disable Android's system notification shade. Nuvia provides its own full notification-centre screen inside the app; Android continues to own the system pull-down shade. When replacement delivery is enabled, Nuvia can post quiet mirror notifications there.

## iLauncher Dynamic Island bridge (0.1.12)

When iLauncher is installed alongside Nuvia, Nuvia sends a package-targeted event to `com.ilauncher.android` when one of its notification islands opens or is dismissed. iLauncher can mirror the active app icon, app name and short notification text inside its home-screen Dynamic Island capsule.

- Nuvia remains responsible for the real Xiaomi HyperOS Focus Notification / HyperIsland surface.
- The iLauncher capsule is a launcher-only visual companion; it does not replace Android's notification shade or create a second notification listener.
- Nuvia sends events only to the explicit iLauncher package. Notification text is passed locally between the two installed apps and is not uploaded.
- If iLauncher is not installed, Nuvia continues to operate normally and ignores the missing receiver.

## First-run setup

1. Open Nuvia and go to **Settings**.
2. Grant **Notification access**. This is required to read notifications from other apps.
3. Grant **Display over other apps** for the fallback capsule on devices without native HyperOS support.
4. On Xiaomi/POCO/Redmi HyperOS, also enable Nuvia's **Focus notifications** and **Show in status bar** permissions for native HyperIsland rendering. On Android 13+, allow Nuvia to post notifications.
5. Open **Apps** and choose which apps Nuvia should manage. Calls, alarms, navigation, ongoing service alerts, group summaries and system notifications are preserved.

When the floating island is disabled, **Quiet original notifications** can be enabled separately to keep selected app alerts in the shade without a second pop-up.

## Audit fixes in 0.1.11

- Rebuilt the Inbox and Apps screens as single scrollable LazyColumn layouts to prevent nested/unbounded lists and clipped content on smaller displays.
- Prevents island pop-ups from being emitted when the quiet-copy channel is blocked or not safely configured, leaving the source notification untouched instead of creating a duplicate pop-up.
- Uses a Nuvia-owned action icon when copying action buttons instead of interpreting foreign-app resource IDs in Nuvia's resource namespace, reducing failures in notification mirroring.
- The Apps screen now initializes selected packages against the installed launcher-app list, avoiding stale package selections in its UI.

- Preserve grouped notifications as source-owned notifications so replacing child alerts cannot leave a stale source-app summary.
- Clear mirrored shade cards for every source-removal reason except the listener-cancel event Nuvia emits after a successful replacement.
- Mark native island cards explicitly so process-restart cleanup cannot cancel unrelated untagged Nuvia notifications.
- Preserve text and data-only RemoteInput entries, including attachment-oriented reply inputs.
- Translate notification semantic-action and inline-reply edit constants to AndroidX equivalents.
- Compare numeric version segments without 32-bit integer overflow.
- Explicitly exclude private notification data from cloud backup and device-to-device transfer rules.

## Full audit corrections in 0.1.9

- Rejects malformed/non-stable release tags and chooses the highest valid stable release that contains both APK and checksum assets.
- Validates that every published release tag exactly matches the Gradle `versionName`.
- Runs JVM unit tests in CI for release tag parsing and numeric version ordering.
- Checks that Nuvia's quiet-copy notification channel is enabled and verifies the mirrored notification is active before cancelling the source notification.
- Does not create an extra island card for notifications deliberately preserved (calls, alarms, ongoing/system alerts).
- Returns a successful fallback-island result only after the overlay is attached and expanded, so a failed overlay does not cause Nuvia to dismiss the original alert.
- Ignores app/user cancellation events when dismissing mapped native island notifications, while intentionally ignoring listener-cancel events used by Nuvia's replacement flow.
- Redacts existing saved notification text and clears active Nuvia shade/island cards when the hide-content privacy setting is enabled.
- Releases in-memory native island ID mappings when Nuvia's timed notification is removed, avoiding stale mappings during long-running sessions.
- Disables Android app backup for the current build because local notification history can contain private message text; this also means preferences/history won't automatically migrate through Android backup.
- Adds signing-keystore patterns to `.gitignore`.

## Settings scrolling

The Home and Settings screens use vertical scrolling so content remains reachable on devices with smaller displays. Inbox and Apps retain their dedicated lazy lists.

## Island display duration

The expanded notification duration is adjustable in Settings → Notification Behaviour from 1 to 15 seconds. It defaults to 5 seconds and applies to both the native HyperOS island and the non-Xiaomi overlay fallback. This controls the expanded island card only; it does not remove the underlying notification from the notification shade.

## Duplicate notification handling
Each quiet copy also uses the originating app's launcher icon as its large notification icon and shows the app name as subtext. Android still attributes the notification itself and its notification group to Nuvia, because Nuvia is the package that posts the mirrored copy.


For selected apps, when the floating island can render, Nuvia now replaces the source alert with a silent copy in the notification shade. The island is the only interrupting pop-up; the quiet copy remains available in the shade with the original content intent and supported actions. The mirror channel uses low importance and no sound or vibration. Calls, alarms, navigation, ongoing service alerts, group summaries and system-category notifications remain untouched. If the island surface or notification-posting permission is unavailable, Nuvia leaves the original notification in place rather than risk losing the alert.

## What the first foundation does

- Captures notifications delivered to Android's `NotificationListenerService`.
- Stores a local, bounded history of up to 100 notification summaries.
- Lets the user select launcher apps individually.
- When the floating island is enabled for a selected app, posts a quiet Nuvia shade copy using the source notification's content intent and up to three original actions, then dismisses the source alert only after the copy is confirmed active. The separate replacement switch can also be used while the island is off.
- Copies Android `RemoteInput` metadata for supported inline-reply actions, then asks Android to dismiss the source notification after the replacement notification has been posted.
- On supported Xiaomi/POCO/Redmi HyperOS devices, publishes native Focus Notifications with the source app's own icon and a permanent empty island when idle. On other Android devices, uses a centred persistent capsule overlay as a fallback.
- Preserves ongoing notifications, foreground-service notifications, group summaries, calls, alarms, media/transport, navigation and system-category notifications.
- Supports a local privacy option that redacts saved inbox content, clears currently visible Nuvia copies/island cards, and hides content in subsequent Nuvia previews and replacements.

### Local notification data and backups

Nuvia currently stores up to 100 notification summaries and app settings in local SharedPreferences. Because these summaries may contain private message text, Android backup is disabled in this build. App settings and history therefore will not be automatically restored by Android device backup; a future explicit encrypted export/import flow is needed for user-controlled migration.

## In-app updates and release signing

Nuvia checks the repository's latest GitHub Release when the Settings screen is opened. When a newer version is published, the app can download its APK and open Android's package installer. Android deliberately requires the user to approve installation; Nuvia cannot silently replace its own APK as an ordinary third-party app.

Production release APKs are signed with one persistent upload key. Before publishing the first release:

1. Generate a private keystore on a trusted computer with the JDK command:
   `keytool -genkeypair -v -keystore nuvia-release.jks -keyalg RSA -keysize 4096 -validity 10000 -alias nuvia`
2. Back up `nuvia-release.jks` securely. Never commit it to this repository or share it publicly.
3. Base64-encode the keystore file and add these repository secrets under **Settings → Secrets and variables → Actions**: `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, and `ANDROID_KEY_PASSWORD`.
4. Publish a GitHub Release using a tag matching the Gradle version, for example `v0.1.4`. The published-release workflow builds a signed release APK and attaches it, with its SHA-256 checksum, to that release.

For PowerShell, create the Base64 value with:
`[Convert]::ToBase64String([IO.File]::ReadAllBytes("nuvia-release.jks"))`

**One-time migration warning:** earlier CI debug APKs were signed with temporary runner-generated debug keys. Android will reject a differently signed APK as an in-place update. The first permanently signed release therefore cannot update an installation made from those old CI debug APKs. Do not uninstall the current installation until any data you need has been backed up; uninstalling normally removes Nuvia's local app data.

## Important Android limitations

The GitHub Release updater is intended for the sideloaded APK distribution. Before publishing Nuvia on Google Play, remove the self-update installer permission and use Play's own update delivery instead: Google Play policy does not allow `REQUEST_INSTALL_PACKAGES` to be used for an app to update itself.

Nuvia is not an OS-level replacement for Android's notification shade. A third-party app cannot own or redesign the system notification panel. It can listen for notifications, publish its own notification, and dismiss the source notification when Android allows it.

Copying a notification's `PendingIntent` and `RemoteInput` preserves the original action objects where the source app supports it, but it cannot guarantee every app's custom action will continue working after the original notification is dismissed. Messaging apps, banking apps, call apps and OEM-modified Android builds may behave differently. This must be tested app-by-app before enabling replacement broadly.

On supported Xiaomi/POCO/Redmi HyperOS firmware, the island is rendered by the system through its Focus Notification protocol, provided the required system permissions are enabled. On other devices, Nuvia uses Android's **Display over other apps** permission for a fallback capsule. That fallback is not a privileged system surface and OEM power management can affect its availability.

## Next build milestones

1. Compile and install on the target Xiaomi/Android device.
2. Verify listener access, app discovery and notification capture.
3. Test copied reply actions on WhatsApp, Telegram, Messages and Gmail before relying on them.
4. Test cancellation/replacement ordering and ensure no original notification disappears when Nuvia fails to post its replacement.
5. Verify native HyperIsland rendering, app-specific icon selection, persistent idle state and dismissal behaviour on the target Xiaomi/HyperOS firmware.
6. Add durable local storage, notification grouping, per-app rules and diagnostics after the core replacement path is stable.

## Source layout

- `app/src/main/java/com/nuvia/app/MainActivity.kt` — Compose UI and navigation.
- `app/src/main/java/com/nuvia/app/data/` — local settings and notification history.
- `app/src/main/java/com/nuvia/app/notifications/` — notification listener, replacement pipeline and floating overlay.
- `app/src/main/AndroidManifest.xml` — permissions and listener service declaration.

## Build configuration

- Android Gradle Plugin: 9.4.0
- Gradle: 9.6.0
- AGP built-in Kotlin support (AGP 9.x); Compose compiler plugin: 2.2.10
- Compose BOM: 2026.09.00
- Java: 17

The versions are pinned rather than using dynamic `+` versions.

## Nuvia 0.1.16 — reliable source-notification replacement

The notification listener no longer uses the restricted `NotificationManager.activeNotifications` API as a synchronous acknowledgement after posting quiet mirrors. That query can fail or return a stale list before Android updates its active-notification snapshot, causing the listener to leave the source heads-up notification visible.

Nuvia now submits the quiet mirror and a per-app group summary that explicitly includes the newly posted notification, then calls `cancelNotification(sourceKey)`. If either Nuvia submission fails, the source alert is retained. This avoids both duplicate heads-up alerts and silently dropped notifications.
