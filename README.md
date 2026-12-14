# WalkCam

An Android app that opens your ultra-wide back camera and automatically switches into Picture-in-Picture (PiP) mode when you leave the app, so you can see where you're walking while using your phone.

## Features

- **Ultra-Wide by Default**: Automatically selects the widest back camera (`0.5x` / `0.6x` on multi-camera devices, or shortest focal length fallback).
- **Auto-Enter PiP**: Minimizes into a floating PiP window automatically when swiping home or switching apps (Android 12+ via `setAutoEnterEnabled`, Android 8.0–11 via `onUserLeaveHint`).
- **Clean PiP View**: Hides all overlay controls inside the PiP window, with a quick PiP action button to toggle between Ultra-Wide and `1.0x`.
- **Selectable PiP Aspect Ratio**: Switch between `3:4`, `9:16`, and `1:1`.

## Building

```bash
./gradlew assembleDebug
```

For a signed release build, provide `keystore.properties` at the project root or set `SIGNING_KEYSTORE_PATH`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, and `SIGNING_KEY_PASSWORD`, then run:

```bash
./gradlew assembleRelease
```
