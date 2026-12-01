# Smart Creator Studio (Android)

An Android Studio starter project for an educational vertical-video creator, based on the supplied sketch.

## Included in this starter build
- Compose-based dark recording workspace following the requested top/header, large presentation area, right rail and footer layout.
- Multi-image import and previous/next slide navigation.
- Front-camera preview using CameraX (camera permission required).
- Basic on-canvas pen strokes, color selection, stroke width and clear-ink action.
- Editable channel name and footer text.
- GitHub Actions workflow that builds and uploads debug and unsigned release APK artifacts.

## Important implementation status
This repository is a functional UI/prototype foundation, **not yet a finished video recorder**. The REC control currently changes UI state only. It does not capture the screen, record microphone/internal audio, composite camera + slides + drawing, or export a finished MP4. Those require the dedicated MediaProjection foreground service, camera frame pipeline, MediaCodec/MediaMuxer compositor, audio synchronization and device testing described in the project brief. Do not publish this starter as a completed recorder.

PDF rendering, image reordering, persistent project database, movable/resizable camera overlay, teleprompter, and signed release configuration are also not yet implemented.

## Build locally
Requirements: Android Studio with JDK 17 and Android SDK Platform 35.

```bash
gradle :app:assembleDebug
```

APK output:
`app/build/outputs/apk/debug/app-debug.apk`

## Build from GitHub
1. Create a new GitHub repository.
2. Upload the contents of this folder to the repository root (not the enclosing ZIP folder).
3. Push to `main` or `master`, or run the workflow manually from Actions.
4. Open the successful **Android APK** workflow run.
5. Download `SmartCreatorStudio-debug` or `SmartCreatorStudio-release-unsigned` from Artifacts.

The unsigned release APK is not suitable for public distribution until it is signed.

## Create a signed release APK
Generate a keystore securely on your computer:

```bash
keytool -genkeypair -v -keystore smartcreator-upload.jks -keyalg RSA -keysize 2048 -validity 10000 -alias upload
```

Keep the keystore and passwords private. For Play Store / public release, configure Android Gradle signing with GitHub Actions secrets (for example `SIGNING_KEYSTORE_BASE64`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD`, `SIGNING_STORE_PASSWORD`) or sign locally in Android Studio. Never commit a keystore or passwords to GitHub.

## Permissions
Camera permission is requested when enabling the face-camera preview. The manifest declares microphone and MediaProjection foreground-service permissions for future recording implementation; the current starter does not start a recording foreground service.

## Suggested next milestone
Implement a MediaProjection foreground service and a tested compositor that combines the rendered presentation canvas, camera frames and microphone audio into one synchronized MP4. Test on real Android 10–15 devices, including interruptions, rotation, thermal limits and low storage.
