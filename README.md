# OneUI Icon Shape

An LSPosed module (libxposed API 101) that forces custom icon shapes on
Samsung One UI Home, Settings, and SystemUI — including legacy
(non-adaptive) icons that One UI normally keeps in its default squircle.

Developed and tested on a Samsung Galaxy S26 Ultra (Android 17,
One UI Home 18.0.07.53, `com.sec.android.app.launcher`).

## Features

- 15 icon shapes: diagonal cut, circle, rounded square, square, squircle,
  hexagon, octagon, diamond, pentagon, teardrop, leaf, arch, shield,
  heart, star
- Per-shape adjustments: scale, rotation, corner smoothing, and a
  diagonal-cut overlay, each shape remembering its own settings
- Applies to the home screen, app drawer, dock, folders, Settings app
  list, and notification shade icons
- Custom per-app icons (including system apps) with direct overlay —
  the image is used as-is unless you press **Save settings** to also
  apply the selected shape
- Icon DB tools: clear, rewrite, and restore One UI Home's icon cache
  database (root)

## Requirements

- Rooted Samsung Galaxy device with LSPosed (libxposed API 101)
- Root access for applying shape changes (the module clears One UI
  Home's icon cache and restarts the launcher/settings)

## Install

1. Install the APK.
2. Enable the module in LSPosed and check the scopes:
   One UI Home, Settings, and SystemUI.
3. Reboot, open the module app, pick a shape, and tap **Save settings**.

## Build

With Gradle (Android Gradle Plugin 8.7.3, JDK 17, compileSdk 35):

```bash
gradle assembleDebug
```

libxposed API/service 101.0.0 are pulled from Maven Central.

`build-manual.sh` is an alternative no-Gradle build
(javac → d8 → aapt2 → zipalign → apksigner) used during development.
It expects the libxposed jars under `libs/` (extracted from the
101.0.0 AARs) and JDK/Android SDK paths via `JAVA_HOME` /
`ANDROID_SDK_ROOT`.

## How it works

One UI Home does not use AOSP Launcher3's icon factory. Icons flow
through Samsung's honeyspace pipeline and are delivered and cached as
bitmaps (`Icon.db`), so intercepting only icon generation is not
enough. The module hooks, among others:

- `LauncherActivityInfoWrapper.semGetBadgedIconForIconTray` and
  `SemWrapperKt.semGetApplicationIconForIconTray` (icon generation)
- `IconAndLabel.getIcon` (cached icon delivery)
- `IconData` constructor (icons are stored already shaped, so cache
  regeneration does not restore the default shape)
- `IconViewImpl.setIcon` (final display point, for custom icons)
- `ApplicationPackageManager` icon methods in Settings/SystemUI

Adaptive icons are recomposed from their original background/foreground
layers (no Samsung plate border baked in), then clipped with the
selected shape mask. Custom/themed icons set by the user are detected
and preserved.

## Disclaimer

This module modifies system UI behavior on a rooted device. Use at
your own risk. Changing only the displayed icon does not modify any
app's APK or signature; the module warns before customizing the icons
of Google Play services, Play Store, and Google Services Framework.

## License

GPL-3.0. See [LICENSE](LICENSE).
