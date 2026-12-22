# ORION Native — isolated preview

This module is intentionally separate from the V4 Web/Termux runtime.

## Included
- Android application shell (com.orion.assistant).
- WebView entry point to the local ORION UI at http://127.0.0.1:3000.
- Horizontal touch-swipe back/forward navigation.
- No camera, microphone, contacts, location, or biometric permissions.

## Not claimed as complete
- This is a native Android host shell, not a full native rewrite of the ORION interface.
- Touch swipes are not camera-based hand-gesture recognition.
- It requires the local ORION Web server to be running on loopback.
- Pairing-token storage, native Termux command bridge, offline asset packaging, lifecycle reconnection, and hardware/device validation remain to be implemented.
- Verify loopback networking behavior during Android testing.

Build/test with Android SDK and Gradle in an isolated copy. Do not replace the existing V4 installation.
