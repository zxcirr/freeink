# FreeInk Android App

Android client for the FreeInk OM6626 electronic shelf labels.

The app uses package name `com.freeink.app`, handles the `freeink://tag` NFC
launch URI, scans before connecting to the tag's static random BLE address,
implements the FreeInk GATT protocol, and renders BWR images, calendar cards,
and text cards.

Build from this directory with the Debian VM toolchain:

```sh
./gradlew assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.
