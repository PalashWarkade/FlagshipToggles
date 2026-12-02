# Flagship Toggles (realme GT 6T, realme UI 7.0 / Android 16)

Kotlin + Jetpack Compose app that pairs with the phone's own Wireless Debugging (no root, PC or Shizuku)
and runs shell commands (`settings put`, `setprop`) to flip system flags.

## Build
1. Open this folder in Android Studio (Ladybug or newer). Let Gradle sync.
2. If `libadb-android` fails to resolve, pick the latest tag on JitPack (github.com/MuntashirAkon/libadb-android) and update `app/build.gradle.kts`.
3. Run > Build APK, install on the phone.

## Use
Connect tab: pair once (split-screen with the Wireless debugging pairing dialog), then Connect.
Toggles tab: switch on a toggle. The app reads the value back and tells you if the system rejected it.
Hunter tab: find real flags. Snapshot A, change a feature in system Settings, Snapshot B, tap a changed key to make a toggle.

## Honest notes
- Not compiled or tested on a device by the author. Expect small fixes (library API names, versions).
- `ro.*` props (e.g. ro.oplus.gaussianlevel, ro.surface_flinger.*) cannot be changed without root.
- `persist.sys.oplus.*` props are often blocked for the adb shell by SELinux. If rejected, use the Hunter to find a `settings` key instead.
- Effects tied to missing code or hardware (e.g. a fingerprint ripple your build does not ship) cannot be added by a toggle.
- Props reset on reboot; a boot notification lets you tap to reconnect and reapply.
