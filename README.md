# PILOT

PILOT is a Turkish-first Android driving assistant. The app combines a small on-device language model, offline Turkish speech recognition, keyless web search, navigation intents, message notification reading and media controls.

## Current implementation

| Capability | Implementation |
|---|---|
| Local AI | Qwen3 0.6B Q4_K_M through llama.cpp JNI (arm64-v8a) |
| Offline speech recognition | Vosk Turkish Small 0.3, microphone foreground service |
| Speech output | Android system TextToSpeech, Turkish locale when installed |
| Web search | DuckDuckGo HTML endpoint with Lite fallback; no search API key |
| Navigation | Google Maps navigation intents; saved home/work destinations |
| Calls | Opens the Android dialer with a supplied number |
| SMS | Opens the SMS composer with number and message prefilled |
| WhatsApp / Telegram | Reads new notification previews after notification-access consent; optional automatic Turkish read-aloud; opens a message share flow for sending |
| Media | Spotify / YouTube Music launch and active-session play/pause/next/previous controls |
| Bluetooth | Opens Android Bluetooth settings for pairing/connection |
| Dashcam | CameraX front/rear lens switching and MP4 recording to Movies/PILOT |
| Driver attention | Front-camera, on-device eye-closure alert using ML Kit face classification |

## First-run local AI installation

The first app launch queues a WorkManager download. It waits for an unmetered connection (normally Wi-Fi) and low-storage constraints are checked before installation.

- Qwen3 0.6B Q4_K_M GGUF: approximately 484 MB. SHA-256 is pinned and verified.
- Vosk Turkish Small 0.3: approximately 35 MB. The official archive is extracted with path traversal and expanded-size checks, then its required Kaldi model files are checked.

The download is stored in private app storage at `filesDir/pilot-models`. The app shows the current asset and download percentage. A minimum of 1.5 GB free space is required to leave room for temporary files and model loading.

## Voice commands

1. Open PILOT and grant microphone permission.
2. Tap **SESLİ** to start the microphone foreground service.
3. Say **"Hey Pilot"** and then a command, for example:
   - "İnternette ara: bugün trafik durumu"
   - "Eve git" / "İşe git" (save the addresses first)
   - "Ara 05..."
   - "SMS gönder 05...: Merhaba"
   - "WhatsApp'tan mesaj gönder: Merhaba"
   - "Son mesajları oku"
   - "Spotify aç", "Müziği durdur", "Sonraki şarkı"
4. Say **"Pilot kapan"** to close the active assistant session while keeping the wake listener active. Say **"Pilot tamamen kapan"** to stop the microphone service.

The voice listener uses Vosk locally. Speech output uses the Turkish voice installed in Android's system TextToSpeech engine; a device may need to install an offline Turkish voice in its system speech settings.

## Privacy and Android restrictions

- WhatsApp and Telegram access is limited to new notification previews delivered by Android after the user enables notification access. PILOT cannot read old chat history or bypass app encryption.
- Automatic message read-aloud is opt-in and can be disabled in the cockpit.
- Sending WhatsApp, Telegram and SMS content opens the target app's compose/share screen. The user chooses the recipient and confirms sending; PILOT does not silently send messages.
- Calls open the dialer; the user confirms the call.
- A foreground microphone notification remains visible while listening. Android controls when background microphone services may run.
- Web search requires internet access. Local Qwen and Vosk inference work offline after the models are installed.
- Google Maps, Spotify and YouTube Music must be installed for their app-specific integrations.

## Safety boundary

PILOT is an assistant, not an autonomous driving system. Dashcam records one selected camera at a time; it does not record front and rear simultaneously. Driver attention only raises a basic alert after a sustained eye-closure estimate. It is not a fatigue diagnosis and can produce false positives or miss real fatigue. Collision avoidance, lane keeping, blind-spot detection and vehicle-speed-aware ADAS are not implemented. Do not rely on PILOT for safety-critical driving decisions.

## Build

Requirements:

- Android Studio with Android SDK 36
- JDK 17
- Android NDK 29.0.13113456
- CMake 3.31.6
- Gradle wrapper 8.13

Windows PowerShell:

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
```

macOS / Linux:

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

The CI workflow compiles the Kotlin app and llama.cpp native arm64 library, runs JVM unit tests, then publishes the debug APK as a GitHub Actions artifact.

See [the physical-device acceptance test plan](docs/DEVICE_TEST_PLAN.md) before using microphone or camera features in a vehicle.
