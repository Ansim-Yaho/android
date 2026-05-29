# SafeHighwayAI Android MVP

SafeHighwayAI is an Android prototype for local-only driving safety monitoring.

The current MVP is designed around one product rule:

```text
Driving-time safety analysis must work without a network connection.
```

The app records sensor/GPS windows, runs local risk scoring, detects candidate driving events, and shows post-drive reports. Server-side realtime AI analysis is intentionally excluded from the Android MVP.

## Current Mode

- Runtime mode: `LOCAL_ONLY`
- Local inference: enabled with bundled TFLite assets
- Realtime server inference: disabled
- Strong/voice alert: disabled
- Foreground monitoring: enabled
- Post-drive report: enabled
- Optional batch upload: planned/post-drive only, never required during driving

## TFLite Assets

The following files are expected under `app/src/main/assets/`:

- `safehighway_sensor8_binary_gru_dynamic_quant.tflite`
- `labels_binary.json`
- `feature_spec.json`
- `preprocess_stats.json`
- `model_version_binary.json`

Input shape is `[1, 100, 8]`: 20 Hz, 5 seconds, 100 timesteps, 8 sensor features.

## Location And Direction

- Speed uses fused location provider data with filtering for stationary GPS jitter.
- While stationary, small GPS jumps are treated as `0.0 km/h`.
- Direction uses phone compass heading while stationary or at very low speed.
- During movement, GPS/provider bearing is preferred for driving direction.

## Driving Event Candidates

The app records candidate events only. They are not legal or medical determinations.

- Harsh braking candidate
- Harsh acceleration candidate
- Sharp turn candidate
- Motion spike candidate

## Server Policy

The Android app does not depend on a server while driving.

Allowed future server responsibilities:

- Optional post-drive batch upload
- Trip backup
- Report/statistics API
- Consent-based model improvement data storage

Excluded from MVP:

- Realtime inference API
- Runtime policy API
- Server-triggered voice or strong alerts

## GitHub Notes

Do not commit:

- `local.properties`
- `.idea/`
- `.gradle/`
- `build/` or `app/build/`
- APK/AAB outputs
- `*.hprof`
- signing keys such as `*.jks` or `*.keystore`

The repository should include Gradle wrapper files, source code, resources, and local TFLite assets only if the model license permits sharing.

## Build

```powershell
.\gradlew.bat :app:assembleDebug
```

Optional tests:

```powershell
.\gradlew.bat :app:testDebugUnitTest
.\gradlew.bat :app:assembleDebugAndroidTest
```

Connected device test:

```powershell
.\gradlew.bat :app:connectedDebugAndroidTest
```
