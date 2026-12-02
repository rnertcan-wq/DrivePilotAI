# VISION Drive 0.2.0

A standalone Android landscape cockpit. This is a fresh project under vision-drive/; it does not replace the old DrivePilotAI application.

## Included
- Turkish wake phrase Hey Vision while the activity is open and the user has enabled listening.
- Turkish Android SpeechRecognizer + TextToSpeech.
- Local voice commands for GPS speed, Google Maps navigation, media controls, app launch and opening the phone dialer for a matching contact.
- Back/front camera preview, local silent MP4 recording, explicit recording controls.
- On-device TensorFlow Lite COCO object detection for cars, trucks, buses, motorcycles, people, traffic lights and stop signs.
- On-device ML Kit Latin OCR for visible text; it announces detected stop signs and selected OCR strings.
- Experimental optical-expansion warning when a tracked vehicle's bounding box grows rapidly.

## Important limits
- This is NOT Android Auto and not a certified ADAS system.
- The following-distance feature does not calculate reliable metres or seconds. It is an experimental visual-approach heuristic and must never be used to decide safe distance or braking.
- COCO object detection can detect a stop sign and traffic lights but is not a Turkish traffic-sign classifier. OCR can read some visible text; it can miss or misread signs.
- The camera and wake-word listener operate only while this activity is in the foreground. Android may stop speech recognition; this app does not secretly listen in the background.
- ChatGPT is opened as a separate app. A third-party app cannot reuse a ChatGPT Plus login as an OpenAI Realtime API credential. A true in-app Live assistant requires an OpenAI API project, a backend that issues ephemeral client tokens, and separate API billing. See https://help.openai.com/en/articles/9039756-managing-billing-for-chatgpt-and-the-api-platform.
- Camera video is silent and saved under the app-specific Movies folder. Review Android camera permissions and storage before use.
- Do not operate the screen or interact with the app while driving. Set up the camera and recording before departure. This prototype is not a substitute for driver attention or vehicle safety systems.

## Build
GitHub Actions downloads the official TensorFlow Lite SSD MobileNet model with metadata and builds the debug APK. The model URL is from TensorFlow's official Android object-detection example:
https://github.com/tensorflow/examples/blob/master/lite/examples/object_detection/android/app/download_models.gradle

Install the generated debug APK only after testing the camera, OCR, audio, GPS, and heat/battery behavior while parked.
