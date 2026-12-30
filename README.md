# SnoreWatch

**YAMNet Acoustic Sleep Guard** — an on-device Android snoring and breathing detection application built with Kotlin, Jetpack Compose, and the **TensorFlow Lite Audio Task Library**.

<p align="center">
  <img src="app/src/main/res/drawable/img_readme_screenshot_1798361402391.jpg" alt="SnoreWatch app screenshot" width="340" />
</p>

---

## Overview

SnoreWatch listens to ambient room audio in real time using Google's **YAMNet** deep audio event classifier running completely on-device. Whenever a recognized sound is detected—such as snoring, breathing, speech, singing, crying, music, or environmental audio—the app displays the live classification, confidence score, and real-time sound level percentage, or labels unclassifiable audio as **`Unknown sound`**.

SnoreWatch treats **`Snoring`** and **`Breathing`** equally as monitored trigger sounds and validates each detected episode against both a **Confidence Threshold** and an **Average Sound Level Threshold** measured strictly during the active snoring or breathing period (excluding quiet gaps between events). When the configured number of consecutive qualifying events occurs within the rolling Detection Window, the app saves the sampled window audio to a WAV file and—when **Alert Notifications** are enabled—wakes the device screen, displays a full-screen **Alert Screen** (**"Snore Detected"** with a large **"Stop Alert"** button), posts a single Android status bar notification, and plays a looping alert sound (at an independent 1–100 loudness scale that can reach maximum device volume regardless of the system Alarm slider) with looping vibration until **"Stop Alert"** is tapped. When **Alert Notifications** are toggled off, detection, consecutive counting, clip capture, and logging continue silently so you can track sleep breathing and snoring overnight without being woken up, then export the complete history to `Download/snoring-log.csv`. Monitoring runs inside a foreground microphone service backed by a partial wake lock so the device stays awake even when the screen turns off.

---

## Features

### Real-Time YAMNet Audio Classification & Sound Level Meter
- Powered by the pre-trained **YAMNet** TensorFlow Lite model (`yamnet.tflite`, 521 AudioSet classes) integrated through `org.tensorflow:tensorflow-lite-task-audio`.
- Displays the live detected sound name, confidence percentage, live dBFS-calibrated sound level (`1%`–`100%`), secondary candidate labels, and a live 28-bar acoustic waveform visualizer.
- Automatically labels audio as **`Unknown sound`** when no class exceeds YAMNet's base recognition score.
- Runs 100% on-device with no network connection or external API required during monitoring.

### Snoring & Breathing Validation Rules, Notifications Toggle & Sliders
- **Combined Snoring & Breathing Triggering**: Both `Snoring` and `Breathing` are monitored identically—each qualifying event counts toward the same consecutive trigger streak.
- **Alert Notifications Toggle Switch** (default **`On`**): Enables or disables alert sound, vibration, full-screen Alert Screen, and status bar notifications. When disabled, silent logging mode keeps snore/breathing detection, consecutive counting, clip recording, cooldown, and logging working as usual without disturbing sleep.
- **Consecutive Snores Slider** (`1` to `5`, default **`2`**): Sets the exact number of consecutive qualifying snoring and/or breathing events required to reach the trigger count.
- **Detection Window Slider** (`1s` to `30s`, default **`10s`**): Sets the rolling time window in which consecutive events must occur and the duration of audio saved when the trigger count is reached.
- **Confidence Threshold Slider** (`70%` to `100%` in **`1%` increments**, default **`80%`**): Sets the minimum YAMNet confidence required for both `Snoring` and `Breathing`.
- **Sound Level Threshold Slider** (`1%` to `100%` in **`1%` increments**, default **`50%`**): Measures the average sound level strictly during each detected snoring or breathing period (ignoring quiet pauses between events), mapped on a logarithmic dBFS scale from the lowest measurable level (`1%`) to maximum full-scale level (`100%`). An event is valid only when both confidence and average sound level meet or exceed their thresholds; any distinct snoring/breathing event below either threshold—or any interrupting non-target active sound—immediately resets the consecutive counter to `0`.
- **Alert Volume Slider (Independent Full-Range App Volume)** (`1` to `100` in steps of **`1`**, default **`80`**): Controls alert loudness independently of Android's global Alarm slider so `100` plays at the true maximum physical volume the device can produce even if the system Alarm volume is turned down. Temporarily and silently maximizes `STREAM_ALARM` headroom only while an alert plays, scales output solely via the app's volume curve (`MediaPlayer` / `ToneGenerator`), and immediately restores the user's exact original global Alarm volume when the alert stops.
- **Exact Episode Deduplication**: Episode-based tracking averages sound levels across overlapping YAMNet frames for each physical snore or breath and counts each continuous period accurately without off-by-one errors.
- **Persistent Settings**: All five slider settings, the Alert Notifications switch, and the Logging toggle are persisted across launches using Jetpack DataStore Preferences.

### Full-Screen Alert Screen, Looping Alerts, WAV Capture & Cooldown
- When the consecutive threshold is reached within the Detection Window, SnoreWatch:
  1. **Saves the Detection Window Audio (Always)**: Snapshots the rolling 16-bit PCM microphone ring buffer over the configured Detection Window duration and writes a local `.wav` file before starting any alert sound.
  2. **Loops Alert Sound & Vibration (When Notifications Enabled)**: Continuously loops the alert sound at the configured independent **Alert Volume** alongside a looping haptic vibration pattern until dismissed.
  3. **Posts a Single Status Bar Notification (When Notifications Enabled)**: Sends one high-priority `CATEGORY_ALARM` notification per alert (never resent during the loop), reusing a single constant ID (`ALERT_NOTIFICATION_ID`) so notifications never accumulate.
  4. **Wakes Screen & Opens Full-Screen Alert Screen (When Notifications Enabled)**: Turns the display on (even from sleep or over the lock screen), keeps the screen awake, pauses YAMNet classification while the alarm is active, and displays **`"Snore Detected"`** with a large **`"Stop Alert"`** button.
- **Stop Alert Dismissal**: Pressing **"Stop Alert"** immediately stops the looping sound and vibration, restores the device's original global Alarm volume, deletes the alert notification from Android's status bar, dismisses the Alert Screen, releases keep-screen-on and wake flags so the display turns back off when returning from sleep, and starts a **10-second cooldown** with a live UI countdown before resuming detection.
- **Test Alert**: Dedicated button (active when Alert Notifications are enabled) to verify the Alert Screen, independent alert volume, looping sound, vibration, and status bar notification before sleep.

### Screen-Off Monitoring & Wake Lock
- Starting monitoring launches `SnoreMonitorService` as a foreground service with `foregroundServiceType="microphone"` and an ongoing status bar notification (with a quick **Stop Monitoring** action).
- Acquires a `PowerManager.PARTIAL_WAKE_LOCK` so the CPU remains awake and audio classification continues reliably even when the screen is turned off.
- Releases the wake lock, stops any active alert (and restores global Alarm volume), closes the microphone and TFLite classifier, and stops the foreground service cleanly when monitoring stops.

### Unlimited Persistent Detection Log, Date/Time Display, Audio Playback, CSV Export & Full Clear
- **Unlimited Event Retention & Synced Counters**: Retains and renders **every** logged `Snoring` and `Breathing` entry (and its saved WAV clip) lazily via `LazyColumn` until manually cleared, keeping the **Snores** and **Alerts** counters strictly synchronized with the list.
- **Date, Time, Confidence & Average Sound Level Readout**: Every logged row stores and displays both the short ISO date (`yyyy-MM-dd`, e.g., `2026-12-30`) directly to the left of the time (`HH:mm:ss`), alongside the event label (`Snoring` or `Breathing`), YAMNet confidence, measured average sound level during that event, and an `ALERT` badge on alert-triggering entries.
- **Inline Play / Stop Controls**: Displays a **Play** button in the log panel directly above each event that reached the consecutive trigger count to play back the recorded Detection Window `.wav` clip. While playing, the button switches to **Stop**, and automatically reverts back to **Play** as soon as playback finishes or is stopped manually.
- **Export to CSV (`Download/snoring-log.csv`)**: Includes an **Export CSV** button that writes all retained log entries in chronological order with a header row (`date_time,sound,confidence_percent,average_sound_level_percent,alert_triggered,audio_clip`) directly to Android's **`Download`** folder as **`snoring-log.csv`** using zero-permission `MediaStore.Downloads` (overwriting any existing `snoring-log.csv` file in place). Date and time are combined into the `date_time` column (`yyyy-MM-dd HH:mm:ss`), and each event's average sound level is exported in `average_sound_level_percent`.
- **Durable Persistence Across Restarts**: Atomically saves all log entries (including date, time, and measured average sound levels), session totals, and recorded audio references to app-private storage (`snore_log.json` and `snore_clips/*.wav`) so complete history and playable recordings reload automatically after force-stops and app restarts.
- **Logging Toggle**: Includes a **Logging: On / Logging: Off** button (enabled by default) to pause or resume appending new entries without interrupting live monitoring or alerts.
- **Complete Clear Action**: Pressing **Clear** stops any active audio playback, resets session counters and the log list, and permanently deletes both the stored log file and all recorded `.wav` audio clips from disk.

### Searchable YAMNet Sounds Catalog
- Includes a **Sounds** button that opens a modal dialog listing all **521** sound classes recognized by YAMNet (formatted cleanly without dashes), complete with instant search filtering and **Alert Trigger** badges highlighting `Snoring` and `Breathing`.

---

## Architecture & Project Structure

```text
app/src/main/java/com/example/
├── MainActivity.kt                          # Edge-to-edge host activity & runtime permission flow
├── AlertActivity.kt                         # Full-screen lock-screen Alert Screen ("Snore Detected" / "Stop Alert")
├── monitor/
│   ├── YamnetAudioClassifier.kt             # TFLite Audio Task Library wrapper, dBFS sound level meter & PCM capture
│   ├── RollingAudioRingBuffer.kt            # Circular 16-bit PCM buffer & WAV file writer
│   ├── SnoreAlertEngine.kt                  # Pure Kotlin episode averaging, confidence/level gating, windowing & 10s cooldown
│   ├── SnoreAlertController.kt              # Process-scoped looping MediaPlayer (independent full-range alarm volume + restore), vibrator & wake lock
│   ├── SnoreAlertNotifier.kt                # Notification channels, single-ID full-screen status bar alerts & AlertActivity launch
│   ├── SnoreMonitorService.kt               # Foreground microphone service + PARTIAL_WAKE_LOCK & silent-mode gating
│   ├── SnoreClipPlayer.kt                   # Main-looper MediaPlayer wrapper with completion watchdog
│   ├── SnoreLogRepository.kt                # Atomic JSON log persistence (date, time, level, clips) & full cleanup
│   ├── SnoreLogCsvExporter.kt               # Zero-permission MediaStore.Downloads exporter (Download/snoring-log.csv, overwrite)
│   ├── SnoreMonitorStateHolder.kt           # Process-scoped StateFlow bridging Service and UI (unlimited log retention)
│   ├── SnoreMonitorViewModel.kt             # ViewModel coordinating DataStore, log persistence, CSV export, playback & service
│   ├── MonitorSettingsRepository.kt         # Jetpack DataStore Preferences persistence
│   ├── SnoreMonitorModels.kt                # UI state, config bounds, date/time formatter & detection models
│   └── YamnetSoundCatalog.kt                # Complete 521-class YAMNet sound list
└── ui/
    ├── SnoreWatchScreen.kt                  # Adaptive Compact/Expanded LazyColumn Material 3 dashboard + Snackbar feedback
    ├── components/
    │   ├── AcousticRadarCard.kt             # Live classification, sound level badge, sonar canvas, waveform & cooldown
    │   ├── AlertRulesCard.kt                # Notifications toggle switch + consecutive, window, confidence, level & volume sliders
    │   ├── DetectionLogSection.kt           # Unlimited lazy log (date+time), Play/Stop clip bar, Export CSV, Logging toggle & Clear
    │   └── SoundsCatalogDialog.kt           # Searchable 521-sound modal dialog
    └── theme/
        ├── Color.kt                         # Nocturnal midnight indigo, teal & amber color palette
        ├── Type.kt                          # Bundled Space Grotesk, Plus Jakarta Sans & JetBrains Mono
        └── Theme.kt                         # Material 3 dark theme and shapes
```

---

## Tech Stack

- **Language & Concurrency**: Kotlin, Kotlin Coroutines, StateFlow
- **UI**: Jetpack Compose, Material Design 3, `LazyColumn`, Adaptive `BoxWithConstraints` layout, Coil
- **Machine Learning**: TensorFlow Lite Audio Task Library (`org.tensorflow:tensorflow-lite-task-audio:0.4.4`) + YAMNet (`yamnet.tflite`)
- **Audio & System APIs**: Foreground Service (`microphone`), `PowerManager.PARTIAL_WAKE_LOCK`, Full-Screen Intent (`USE_FULL_SCREEN_INTENT`), `AudioManager` (transient alarm focus & full-headroom volume restore), `MediaPlayer`, `ToneGenerator`, `VibratorManager` / `VibrationEffect`, `NotificationCompat`, `MediaStore.Downloads` (zero-permission CSV export)
- **Persistence & Export**: Jetpack DataStore Preferences (settings), atomic JSON + WAV files in app-private storage (unlimited detection log and recorded clips), and RFC-4180 CSV export to `Download/snoring-log.csv`
- **Testing**: JUnit 4, Robolectric

---

## Permissions

| Permission | Purpose |
| --- | --- |
| `RECORD_AUDIO` | Captures live microphone audio for on-device YAMNet classification, sound level measurement, and alert clip recording (requested at runtime). |
| `POST_NOTIFICATIONS` | Displays status bar alerts and the ongoing monitoring notification on Android 13+ (requested at runtime). |
| `FOREGROUND_SERVICE` & `FOREGROUND_SERVICE_MICROPHONE` | Runs continuous microphone classification in the foreground when backgrounded or screen-off. |
| `WAKE_LOCK` | Holds a `PARTIAL_WAKE_LOCK` while monitoring so the device does not sleep, and briefly wakes the screen when an alert triggers. |
| `USE_FULL_SCREEN_INTENT` | Wakes the display and presents the full-screen Alert Screen over the lock screen when an alert triggers while the screen is off. |
| `VIBRATE` | Loops device vibration when consecutive snoring or breathing sounds trigger an alert until Stop Alert is tapped. |

---

## Building & Running Tests

The official `yamnet.tflite` model is automatically downloaded and bundled uncompressed into `app/src/main/assets/yamnet.tflite` during the Gradle `preBuild` phase (`downloadYamnetModel` task).

```bash
# Build the debug APK
./gradlew :app:assembleDebug

# Run unit and Robolectric tests
./gradlew :app:testDebugUnitTest
```
