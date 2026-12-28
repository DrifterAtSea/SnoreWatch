# SnoreWatch

**YAMNet Acoustic Sleep Guard** — an on-device Android snoring and breathing detection application built with Kotlin, Jetpack Compose, and the **TensorFlow Lite Audio Task Library**.

<p align="center">
  <img src="app/src/main/res/drawable/img_readme_screenshot_1798361402391.jpg" alt="SnoreWatch app screenshot" width="340" />
</p>

---

## Overview

SnoreWatch listens to ambient room audio in real time using Google's **YAMNet** deep audio event classifier running completely on-device. Whenever a recognized sound is detected—such as snoring, breathing, speech, singing, crying, music, or environmental audio—the app displays the live classification and confidence score, or labels unclassifiable audio as **`Unknown sound`**.

SnoreWatch treats **`Snoring`** and **`Breathing`** equally as monitored trigger sounds. When a configurable number of consecutive snoring and/or breathing events meeting your confidence threshold occur within a rolling detection window, the app saves the sampled detection-window audio to a WAV file, plays an audible alert, vibrates the device, posts a single overwriting Android status bar notification, and enters a 10-second cooldown before resuming detection. Monitoring runs inside a dedicated foreground microphone service backed by a partial wake lock so the device stays awake even when the screen turns off.

---

## Features

### Real-Time YAMNet Audio Classification
- Powered by the pre-trained **YAMNet** TensorFlow Lite model (`yamnet.tflite`, 521 AudioSet classes) integrated through `org.tensorflow:tensorflow-lite-task-audio`.
- Displays the live detected sound name, confidence percentage, secondary candidate labels, and a live 28-bar acoustic waveform visualizer.
- Automatically labels audio as **`Unknown sound`** when no class exceeds YAMNet's base recognition score.
- Runs 100% on-device with no network connection or external API required during monitoring.

### Snoring & Breathing Detection Rules & Threshold Sliders
- **Combined Snoring & Breathing Triggering**: Both `Snoring` and `Breathing` are monitored identically—each qualifying event counts toward the same consecutive trigger streak.
- **Consecutive Snores Slider** (`1` to `5`, default **`2`**): Sets the exact number of consecutive qualifying snoring and/or breathing events required to trigger an alert.
- **Detection Window Slider** (`1s` to `30s`, default **`10s`**): Sets the rolling time window in which the consecutive events must occur (and the duration of audio saved when an alert triggers).
- **Confidence Threshold Slider** (`70%` to `100%` in **`1%` increments**, default **`80%`**): Sets the minimum YAMNet confidence required for both `Snoring` and `Breathing` events to count. Any distinct snoring or breathing sound detected below this threshold—or any interrupting non-target active sound—immediately resets the consecutive counter to `0`.
- **Exact Event Deduplication**: Rising-edge and refractory tracking ensures a single physical snore or breath spanning multiple overlapping YAMNet inference buffers (including its trailing decay tail) is counted exactly once and never causes off-by-one counts or false resets.
- **Persistent Settings**: All slider settings and the logging toggle are persisted across launches using Jetpack DataStore Preferences.

### Multi-Modal Alerts, Audio Clip Capture & 10-Second Cooldown
- When the consecutive threshold is reached within the detection window, SnoreWatch:
  1. **Saves the Detection Window Audio**: Snapshots the rolling 16-bit PCM microphone ring buffer over the configured Detection Window duration and writes a local `.wav` file before playing the alert sound.
  2. **Plays an audible alert tone** (system notification/alarm ringtone with `ToneGenerator` fallback).
  3. **Vibrates the phone** with a distinct waveform haptic pattern.
  4. **Posts a high-priority Android status bar notification**.
- **Single Overwriting Status Bar Notification**: Cancels and reuses a single constant alert notification ID (`ALERT_NOTIFICATION_ID`) on every alert so status bar notifications overwrite cleanly instead of accumulating.
- **Post-Alert Cooldown**: Enforces a strict **10-second cooldown** with a live countdown bar before resuming detection.
- **Test Alert**: Dedicated button to verify alert sound, vibration, and status bar notifications before sleep.

### Screen-Off Monitoring & Wake Lock
- Starting monitoring launches `SnoreMonitorService` as a foreground service with `foregroundServiceType="microphone"` and an ongoing status bar notification (with a quick **Stop Monitoring** action).
- Acquires a `PowerManager.PARTIAL_WAKE_LOCK` so the CPU remains awake and audio classification continues reliably even when the screen is turned off.
- Releases the wake lock, closes the microphone and TFLite classifier, and stops the foreground service cleanly when monitoring stops.

### Persistent Detection Log, Inline Audio Playback & Full Clear
- **Filtered Event Log**: Records only qualifying `Snoring` and `Breathing` detections (with label, timestamp, YAMNet confidence, and an `ALERT` badge on threshold-triggering entries) rather than flooding the log with ambient sounds.
- **Inline Play / Stop Controls**: Displays a **Play** button in the log panel directly above each triggering event to play back the recorded Detection Window `.wav` clip. While playing, the button switches to **Stop**, and automatically reverts back to **Play** as soon as playback finishes or is stopped manually.
- **Durable Persistence Across Restarts**: Atomically saves log entries, session totals, and recorded audio references to app-private storage (`snore_log.json` and `snore_clips/*.wav`) so history and playable recordings reload automatically after force-stops and app restarts.
- **Logging Toggle**: Includes a **Logging: On / Logging: Off** button (enabled by default) to pause or resume appending new entries without interrupting live monitoring or alerts.
- **Complete Clear Action**: Pressing **Clear** stops any active audio playback, resets session counters and the log list, and deletes both the stored log file and all recorded `.wav` audio clips from disk.

### Searchable YAMNet Sounds Catalog
- Includes a **Sounds** button that opens a modal dialog listing all **521** sound classes recognized by YAMNet (formatted cleanly without dashes), complete with instant search filtering and **Alert Trigger** badges highlighting `Snoring` and `Breathing`.

---

## Architecture & Project Structure

```text
app/src/main/java/com/example/
├── MainActivity.kt                          # Edge-to-edge host activity & runtime permission flow
├── monitor/
│   ├── YamnetAudioClassifier.kt             # TFLite Audio Task Library wrapper + rolling PCM capture
│   ├── RollingAudioRingBuffer.kt            # Circular 16-bit PCM buffer & WAV file writer
│   ├── SnoreAlertEngine.kt                  # Pure Kotlin deduplication, confidence gating, windowing & 10s cooldown
│   ├── SnoreMonitorService.kt               # Foreground microphone service + PARTIAL_WAKE_LOCK lifecycle
│   ├── SnoreAlertNotifier.kt                # Sound playback, vibration & single-ID status bar notifications
│   ├── SnoreClipPlayer.kt                   # Main-looper MediaPlayer wrapper with completion watchdog
│   ├── SnoreLogRepository.kt                # Atomic JSON log persistence & full WAV/log cleanup
│   ├── SnoreMonitorStateHolder.kt           # Process-scoped StateFlow bridging Service and UI
│   ├── SnoreMonitorViewModel.kt             # ViewModel coordinating DataStore, log persistence, playback & service
│   ├── MonitorSettingsRepository.kt         # Jetpack DataStore Preferences persistence
│   ├── SnoreMonitorModels.kt                # UI state, config bounds, and detection models
│   └── YamnetSoundCatalog.kt                # Complete 521-class YAMNet sound list
└── ui/
    ├── SnoreWatchScreen.kt                  # Adaptive Compact/Expanded Material 3 dashboard
    ├── components/
    │   ├── AcousticRadarCard.kt             # Live classification, animated sonar canvas, waveform & cooldown
    │   ├── AlertRulesCard.kt                # Consecutive count, detection window & confidence sliders
    │   ├── DetectionLogSection.kt           # Persistent log, inline Play/Stop clip bar, Logging toggle & Clear
    │   └── SoundsCatalogDialog.kt           # Searchable 521-sound modal dialog
    └── theme/
        ├── Color.kt                         # Nocturnal midnight indigo, teal & amber color palette
        ├── Type.kt                          # Bundled Space Grotesk, Plus Jakarta Sans & JetBrains Mono
        └── Theme.kt                         # Material 3 dark theme and shapes
```

---

## Tech Stack

- **Language & Concurrency**: Kotlin, Kotlin Coroutines, StateFlow
- **UI**: Jetpack Compose, Material Design 3, Adaptive `BoxWithConstraints` layout, Coil
- **Machine Learning**: TensorFlow Lite Audio Task Library (`org.tensorflow:tensorflow-lite-task-audio:0.4.4`) + YAMNet (`yamnet.tflite`)
- **Audio & System APIs**: Foreground Service (`microphone`), `PowerManager.PARTIAL_WAKE_LOCK`, `MediaPlayer`, `VibratorManager` / `VibrationEffect`, `NotificationCompat`, `RingtoneManager` / `ToneGenerator`
- **Persistence**: Jetpack DataStore Preferences (settings) & atomic JSON + WAV files in app-private storage (detection log and recorded clips)
- **Testing**: JUnit 4, Robolectric

---

## Permissions

| Permission | Purpose |
| --- | --- |
| `RECORD_AUDIO` | Captures live microphone audio for on-device YAMNet classification and alert clip recording (requested at runtime). |
| `POST_NOTIFICATIONS` | Displays status bar alerts and the ongoing monitoring notification on Android 13+ (requested at runtime). |
| `FOREGROUND_SERVICE` & `FOREGROUND_SERVICE_MICROPHONE` | Runs continuous microphone classification in the foreground when backgrounded or screen-off. |
| `WAKE_LOCK` | Holds a `PARTIAL_WAKE_LOCK` while monitoring so the device does not sleep. |
| `VIBRATE` | Vibrates the device when consecutive snoring or breathing sounds trigger an alert. |

---

## Building & Running Tests

The official `yamnet.tflite` model is automatically downloaded and bundled uncompressed into `app/src/main/assets/yamnet.tflite` during the Gradle `preBuild` phase (`downloadYamnetModel` task).

```bash
# Build the debug APK
./gradlew :app:assembleDebug

# Run unit and Robolectric tests
./gradlew :app:testDebugUnitTest
```
