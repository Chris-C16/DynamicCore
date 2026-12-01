# DynamicCore

Modular Android app for DynamicLyrics, DynamicFootball, and local Life360 geofencing on Android 14+ / HyperOS.

## Modules

- `:core`: shared `IslandModule`/`IslandContent` contracts, priority alert queue, compact-module selector, and single-notification router.
- `:features:lyrics`: migrated DynamicLyrics services, synchronized lyrics, media metadata/codec detection, HyperIsland payloads, AGSL and resources.
- `:features:football`: migrated notification parsers, match state/ingestion, team and competition artwork, payloads, shader, UI, and unit tests.
- `:features:location`: authorized Life360 REST data source, Keystore-encrypted bearer token in DataStore, local places/geofence transitions, settings UI, foreground polling and Mock/Test alert.
- `:onboarding`: unified notification/listener, restricted-settings guidance, battery and HyperOS autostart setup.
- `:wear`: migrated DynamicLyrics Wear OS companion app and sync bridge.

The original `bitchord-repo` and `DynamicFootball` source directories are read-only migration references and are excluded from this repository's Git tracking.

## Build

Use JDK 17 and Android SDK Platform 36:

```shell
./gradlew testDebugUnitTest :app:assembleDebug :app:assembleRelease :wear:assembleDebug
```

The integrated phone app keeps the existing feature UI entry points and routes all HyperIsland notifications through one app notification id. Compact-module selection is in the Island tab; critical alerts temporarily preempt the selected base content. The Wear companion remains a separate APK.

Life360 calls require a user-authorized bearer token and only expose data returned by the service. This app does not bypass subscription, authentication, or access controls. WorkManager's periodic fallback is at least 15 minutes; the 2–3 minute interval requires the user-started ongoing foreground service and remains subject to Android/HyperOS background limits.

Xiaomi `miui.focus.*` payloads are vendor-specific. Verify the small/expanded presentation on a compatible HyperOS device; standard Android notifications remain available elsewhere.
