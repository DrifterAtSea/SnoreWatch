# SnoreWatch

**YAMNet Acoustic Sleep Guard** — an on-device Android snoring detection application built with Kotlin, Jetpack Compose, and the **TensorFlow Lite Audio Task Library**.

<p align="center">
  <img src="app/src/main/res/drawable/img_readme_screenshot_1798361402391.jpg" alt="SnoreWatch app screenshot" width="340" />
</p>

---

## Overview

SnoreWatch listens to ambient room audio in real time using Google's **YAMNet** deep audio event classifier running completely on-device. Whenever a recognized sound is detected—such as snoring, speech, singing, crying, music, or environmental audio—the app displays the live classification and confidence score, or labels unclassifiable audio as **`Unknown sound`**.

When a configurable number of consecutive snores occur within a configurable rolling time window, SnoreWatch immediately alerts the user with an audible sound, vibration, and an Android status bar notification, then enters a 10-second cooldown before resuming detection. Monitoring runs inside a dedicated foreground microphone service backed by a partial wake lock so the device stays awake and continues detecting even when the screen turns off.

---

## Features

### Real-Time YAMNet Audio Classification
- Powered by the pre-trained **YAMNet** TensorFlow Lite model (`yamnet.tflite`, 521 AudioSet classes) integrated through `org.tensorflow:tensorflow-lite-task-audio`.
- Displays the live detected sound name, confidence score, secondary candidate labels, and a live 28-bar acoustic waveform visualizer.
- Automatically labels audio as **`Unknown sound`** when no class exceeds YAMNet's recognition confidence threshold.
- Runs 100% on-device with no network connection or external API required during monitoring.

### Configurable Snore Alert Thresholds
- **Consecutive Snores Slider** (`1` to `5`, default **`2`**): Sets the exact number of distinct consecutive snores required to trigger an alert.
- **Detection Window Slider** (`1s` to `30s`, default **`10s`**): Sets the rolling time window in which consecutive snores must occur.
- **Exact Snore Deduplication**: Rising-edge and refractory event tracking ensures a single physical snore spanning multiple overlapping YAMNet inference buffers is counted exactly once, keeping alert counts strictly aligned with the slider setting.
- **Persistent Settings**: Slider values and logging preferences are persisted locally with Jetpack DataStore Preferences.

### Multi-Modal Alerts & 10-Second Cooldown
- Triggering an alert simultaneously:
  1. Plays an audible alert tone (system notification/alarm ringtone with `ToneGenerator` fallback).
  2. Vibrates the phone with a distinct waveform haptic pattern.
  3. Posts a high-priority Android status bar notification.
- **Non-Accumulating Status Bar Notifications**: Reuses and cancels a single constant alert notification ID (`ALERT_NOTIFICATION_ID`) before posting each new alert so notifications overwrite cleanly instead of stacking.
- **Post-Alert Cooldown**: Enforces a strict **10-second cooldown** with a live UI countdown bar before resuming snore counting.
- **Test Alert**: Dedicated button to verify alert sound, vibration, and status bar notifications before sleep.

### Screen-Off Monitoring & Wake Lock
- Starting monitoring launches `SnoreMonitorService` as a foreground service with `foregroundServiceType="microphone"` and a persistent status bar notification (including a quick **Stop Monitoring** action).
- Acquires a `PowerManager.PARTIAL_WAKE_LOCK` so the CPU remains awake and audio classification continues reliably even when the screen is turned off.
- Releases the wake lock, closes the microphone and TFLite classifier, and stops the foreground service cleanly when monitoring stops.

### Snore-Only Detection Log & Logging Toggle
- Records **only detected snoring events** (with timestamp, YAMNet confidence, and an `ALERT` badge on threshold-triggering snores) rather than flooding the log with every ambient sound.
- Includes a **Logging: On / Logging: Off** button (enabled by default) to pause or resume log recording without affecting live monitoring or alerts, plus a **Clear** action and live session counters for total snores and alerts.

### Searchable YAMNet Sounds Catalog
- Includes a **Sounds** button that opens a modal dialog listing all **521** sound classes recognized by YAMNet (formatted cleanly without dashes), complete with instant search filtering and a highlight badge for `Snoring`.

---

## Architecture & Project Structure

```text
app/src/main/java/com/example/
├── MainActivity.kt                          # Edge-to-edge host activity & runtime permission flow
├── monitor/
│   ├── YamnetAudioClassifier.kt             # TFLite Audio Task Library wrapper (AudioClassifier + TensorAudio)
│   ├── SnoreAlertEngine.kt                  # Pure Kotlin snore deduplication, windowing & 10s cooldown engine
│   ├── SnoreMonitorService.kt               # Foreground microphone service + PARTIAL_WAKE_LOCK lifecycle
│   ├── SnoreAlertNotifier.kt                # Sound playback, vibration & single-ID status bar notifications
│   ├── SnoreMonitorStateHolder.kt           # Process-scoped StateFlow bridging Service and UI
│   ├── SnoreMonitorViewModel.kt             # ViewModel syncing DataStore preferences and service actions
│   ├── MonitorSettingsRepository.kt         # Jetpack DataStore Preferences persistence
│   ├── SnoreMonitorModels.kt                # UI state, config bounds, and detection models
│   └── YamnetSoundCatalog.kt                # Complete 521-class YAMNet sound list
└── ui/
    ├── SnoreWatchScreen.kt                  # Adaptive Compact/Expanded Material 3 dashboard
    ├── components/
    │   ├── AcousticRadarCard.kt             # Live classification, animated sonar canvas, waveform & cooldown
    │   ├── AlertRulesCard.kt                # Consecutive snores & detection window sliders
    │   ├── DetectionLogSection.kt           # Snore-only log, Logging On/Off toggle & session counters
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
- **Background & System APIs**: Foreground Service (`microphone`), `PowerManager.PARTIAL_WAKE_LOCK`, `VibratorManager` / `VibrationEffect`, `NotificationCompat`, `RingtoneManager` / `ToneGenerator`
- **Persistence**: Jetpack DataStore Preferences
- **Testing**: JUnit 4, Robolectric

---

## Permissions

| Permission | Purpose |
| --- | --- |
| `RECORD_AUDIO` | Captures live microphone audio for on-device YAMNet classification (requested at runtime). |
| `POST_NOTIFICATIONS` | Displays status bar snore alerts and the ongoing monitoring notification on Android 13+ (requested at runtime). |
| `FOREGROUND_SERVICE` & `FOREGROUND_SERVICE_MICROPHONE` | Runs continuous microphone classification in the foreground when backgrounded or screen-off. |
| `WAKE_LOCK` | Holds a `PARTIAL_WAKE_LOCK` while monitoring so the device does not sleep. |
| `VIBRATE` | Vibrates the device when consecutive snores trigger an alert. |

---

## Building & Running Tests

The official `yamnet.tflite` model is automatically downloaded and bundled uncompressed into `app/src/main/assets/yamnet.tflite` during the Gradle `preBuild` phase (`downloadYamnetModel` task).

```bash
# Build the debug APK
./gradlew :app:assembleDebug

# Run unit and Robolectric tests
./gradlew :app:testDebugUnitTest
```
