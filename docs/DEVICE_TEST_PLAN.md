# PILOT device test plan

The GitHub Actions build can verify compilation and JVM logic, but camera, microphone, OEM power management and app-to-app flows require a real Android phone. Use this checklist on an arm64 Android device.

## First-run installation

1. Install the debug APK and open PILOT.
2. Connect to Wi-Fi and keep at least 1.5 GB free.
3. Confirm the model status advances from waiting to Qwen/Vosk download progress.
4. Wait until Qwen3 is loaded and the Turkish Vosk model has been extracted.
5. Close and reopen the app; confirm the model is reused instead of downloaded again.
6. Disable Wi-Fi and ask a normal question; local Qwen should still answer.

## Web search

1. Reconnect to the internet.
2. Search for a current topic using **WEB ARA**.
3. Confirm the result cards contain titles, snippets and HTTP(S) links.
4. Open a result and confirm the browser opens the matching page.
5. If the main DuckDuckGo HTML endpoint is challenged, confirm the Lite fallback returns results.

## Voice

1. Grant microphone permission and tap **SESLİ**.
2. Say “Hey Pilot”; confirm the wake response.
3. Say “İnternette ara: ...”; confirm the web results and spoken summary.
4. Say a second command without repeating the wake phrase.
5. Say “Pilot kapan”; confirm the wake listener returns to standby.
6. Say “Pilot tamamen kapan”; confirm the microphone foreground service stops.
7. Repeat after locking the phone and after switching apps; record OEM-specific background restrictions.

## Android actions

- Save home/work addresses and test “Eve git” and “İşe git”.
- Test a numeric phone call; confirm the dialer opens without placing a call automatically.
- Test SMS, WhatsApp and Telegram; confirm each compose/share screen opens and requires the user to press Send.
- Enable notification access, receive a new WhatsApp/Telegram message, then use “Son mesajları oku”.
- Toggle automatic message read-aloud and confirm it can be disabled.
- Open Spotify and YouTube Music; test play, pause, next and previous with an active media session.
- Open Bluetooth settings and pair/connect the car audio system manually.

## Camera

- Grant camera and microphone permissions.
- Record rear-camera video, stop it and confirm the MP4 appears in Movies/PILOT.
- Switch to the front camera and repeat.
- Confirm switching is blocked while recording.
- Open HEY VISION, look toward the camera and confirm the face/eye status updates.
- Close both camera activities and confirm the camera indicator disappears.

## Safety and limitations

- Dashcam currently records one selected lens at a time, not front and rear simultaneously.
- The eye-closure feature is a basic visual alert only. Glasses, lighting, camera angle, head pose and motion can affect results.
- Collision avoidance, lane keeping, blind-spot detection and vehicle-speed-aware ADAS are not part of this build.
- Do not use PILOT camera alerts as a substitute for driving attention or vehicle safety systems.
