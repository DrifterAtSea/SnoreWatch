# SnoreWatch

**YAMNet Acoustic Sleep Guard** — an on-device Android snoring and breathing detection application built with Kotlin, Jetpack Compose, and the **TensorFlow Lite Audio Task Library**.

<p align="center">
  <img src="app/src/main/res/drawable/img_readme_screenshot_1798361402391.jpg" alt="SnoreWatch app screenshot" width="340" />
</p>

---

## Overview

SnoreWatch listens to ambient room audio in real time using Google's **YAMNet** deep audio event classifier running completely on-device. Whenever a recognized sound is detected—such as snoring, breathing, speech, singing, crying, music, or environmental audio—the app displays the live classification, confidence score, and real-time sound level percentage, or labels unclassifiable audio as **`Unknown sound`**.

SnoreWatch treats **`Snoring`** and **`Breathing`** equally as monitored trigger sounds and validates each detected episode against both a **Confidence Threshold** and an **Average Sound Level Threshold** measured strictly during the active snoring or breathing period (excluding quiet gaps between events). When the configured number of consecutive qualifying events occurs within the rolling Detection Window, the app saves the sampled window audio to a WAV file, wakes the device screen, displays a full-screen **Alert Screen** (**"Snore Detected"** with a large **"Stop Alert"** button), posts a single Android status bar notification, and plays a looping alert sound (using an app-only volume slider) with looping vibration until **"Stop Alert"** is tapped. Monitoring runs inside a foreground microphone service backed by a partial wake lock so the device stays awake even when the screen turns off.

---

## Features

### Real-Time YAMNet Audio Classification & Sound Level Meter
- Powered by the pre-trained **YAMNet** TensorFlow Lite model (`yamnet.tflite`, 521 AudioSet classes) integrated through `org.tensorflow:tensorflow-lite-task-audio`.
- Displays the live detected sound name, confidence percentage, live dBFS-calibrated sound level (`1%`–`100%`), secondary candidate labels, and a live 28-bar acoustic waveform visualizer.
- Automatically labels audio as **`Unknown sound`** when no class exceeds YAMNet's base recognition score.
- Runs 100% on-device with no network connection or external API required during monitoring.

### Snoring & Breathing Validation Rules & Threshold Sliders
- **Combined Snoring & Breathing Triggering**: Both `Snoring` and `Breathing` are monitored identically—each qualifying event counts toward the same consecutive trigger streak.
- **Consecutive Snores Slider** (`1` to `5`, default **`2`**): Sets the exact number of consecutive qualifying snoring and/or breathing events required to trigger an alert.
- **Detection Window Slider** (`1s` to `30s`, default **`10s`**): Sets the rolling time window in which consecutive events must occur and the duration of audio saved when an alert triggers.
- **Confidence Threshold Slider** (`70%` to `100%` in **`1%` increments**, default **`80%`**): Sets the minimum YAMNet confidence required for both `Snoring` and `Breathing`.
- **Sound Level Threshold Slider** (`1%` to `100%` in **`1%` increments**, default **`50%`**): Measures the average sound level strictly during each detected snoring or breathing period (ignoring quiet pauses between events), mapped on a logarithmic dBFS scale from the lowest measurable level (`1%`) to maximum full-scale level (`100%`). An event is valid only when both confidence and average sound level meet or exceed their thresholds; any distinct snoring/breathing event below either threshold—or any interrupting non-target active sound—immediately resets the consecutive counter to `0`.
- **Alert Volume Slider (App-Only)** (`1` to `100` in steps of **`1`**, default **`80`**): Controls only the loudness of this app's alert sound (`MediaPlayer` gain / per-instance `ToneGenerator`) without altering Android's global device volume streams.
- **Exact Episode Deduplication**: Episode-based tracking averages sound levels across overlapping YAMNet frames for each physical snore or breath and counts each continuous period accurately without off-by-one errors.
- **Persistent Settings**: All five slider settings and the logging toggle are persisted across launches using Jetpack DataStore Preferences.

### Full-Screen Alert Screen, Looping Alerts, WAV Capture & Cooldown
- When the consecutive threshold is reached within the Detection Window, SnoreWatch:
  1. **Saves the Detection Window Audio**: Snapshots the rolling 16-bit PCM microphone ring buffer over the configured Detection Window duration and writes a local `.wav` file before starting the alert sound.
  2. **Loops Alert Sound & Vibration**: Continuously loops the alert sound at the configured app-only **Alert Volume** alongside a looping haptic vibration pattern until dismissed.
  3. **Posts a Single Status Bar Notification**: Sends one high-priority `CATEGORY_ALARM` notification per alert (never resent during the loop), reusing a single constant ID (`ALERT_NOTIFICATION_ID`) so notifications never accumulate.
  4. **Wakes Screen & Opens Full-Screen Alert Screen**: Turns the display on (even from sleep or over the lock screen), keeps the screen awake, pauses YAMNet classification while the alarm is active, and displays **`"Snore Detected"`** with a large **`"Stop Alert"`** button.
- **Stop Alert Dismissal**: Pressing **"Stop Alert"** immediately stops the looping sound and vibration, deletes the alert notification from Android's status bar, dismisses the Alert Screen, releases keep-screen-on and wake flags so the display turns back off when returning from sleep, and starts a **10-second cooldown** with a live UI countdown before resuming detection.
- **Test Alert**: Dedicated button to verify the Alert Screen, app-only alert volume, looping sound, vibration, and status bar notification before sleep.

### Screen-Off Monitoring & Wake Lock
- Starting monitoring launches `SnoreMonitorService` as a foreground service with `foregroundServiceType="microphone"` and an ongoing status bar notification (with a quick **Stop Monitoring** action).
- Acquires a `PowerManager.PARTIAL_WAKE_LOCK` so the CPU remains awake and audio classification continues reliably even when the screen is turned off.
- Releases the wake lock, stops any active alert, closes the microphone and TFLite classifier, and stops the foreground service cleanly when monitoring stops.

### Unlimited Persistent Detection Log, Inline Audio Playback & Full Clear
- **Unlimited Event Retention & Synced Counters**: Retains and renders **every** logged `Snoring` and `Breathing` entry (and its saved WAV clip) lazily via `LazyColumn` until manually cleared, keeping the **Snores** and **Alerts** counters strictly synchronized with the list.
- **Confidence & Average Sound Level Readout**: Each logged row displays the event label (`Snoring` or `Breathing`), timestamp, YAMNet confidence, measured average sound level during that event, and an `ALERT` badge on threshold-triggering entries.
- **Inline Play / Stop Controls**: Displays a **Play** button in the log panel directly above each triggering event to play back the recorded Detection Window `.wav` clip. While playing, the button switches to **Stop**, and automatically reverts back to **Play** as soon as playback finishes or is stopped manually.
- **Durable Persistence Across Restarts**: Atomically saves all log entries, measured average sound levels, session totals, and recorded audio references to app-private storage (`snore_log.json` and `snore_clips/*.wav`) so complete history and playable recordings reload automatically after force-stops and app restarts.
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
│   ├── SnoreAlertController.kt              # Process-scoped looping MediaPlayer (app-only volume), looping vibrator & screen wake lock
│   ├── SnoreAlertNotifier.kt                # Notification channels, single-ID full-screen status bar alerts & AlertActivity launch
│   ├── SnoreMonitorService.kt               # Foreground microphone service + PARTIAL_WAKE_LOCK lifecycle
│   ├── SnoreClipPlayer.kt                   # Main-looper MediaPlayer wrapper with completion watchdog
│   ├── SnoreLogRepository.kt                # Atomic JSON log persistence & full WAV/log cleanup
│   ├── SnoreMonitorStateHolder.kt           # Process-scoped StateFlow bridging Service and UI (unlimited log retention)
│   ├── SnoreMonitorViewModel.kt             # ViewModel coordinating DataStore, log persistence, playback & service
│   ├── MonitorSettingsRepository.kt         # Jetpack DataStore Preferences persistence
│   ├── SnoreMonitorModels.kt                # UI state, config bounds, and detection models
│   └── YamnetSoundCatalog.kt                # Complete 521-class YAMNet sound list
└── ui/
    ├── SnoreWatchScreen.kt                  # Adaptive Compact/Expanded LazyColumn Material 3 dashboard
    ├── components/
    │   ├── AcousticRadarCard.kt             # Live classification, sound level badge, sonar canvas, waveform & cooldown
    │   ├── AlertRulesCard.kt                # Consecutive count, window, confidence, sound level & app-only alert volume sliders
    │   ├── DetectionLogSection.kt           # Unlimited lazy log, inline Play/Stop clip bar, Logging toggle & Clear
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
- **Audio & System APIs**: Foreground Service (`microphone`), `PowerManager.PARTIAL_WAKE_LOCK`, Full-Screen Intent (`USE_FULL_SCREEN_INTENT`), `MediaPlayer` (app-only volume & looping playback), `ToneGenerator`, `VibratorManager` / `VibrationEffect`, `NotificationCompat`
- **Persistence**: Jetpack DataStore Preferences (settings) & atomic JSON + WAV files in app-private storage (unlimited detection log and recorded clips)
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
