# Clearway

A sleek, dark-mode native Android navigation and live road-network companion app built with **Kotlin**, **Jetpack Compose**, **MapLibre Native Android**, and the **Jetpack Car App Library (Android Auto)**.

## Features

- **Dark Vector Cartography**: Custom charcoal MapLibre style (`clearway_dark_style.json`) backed by OpenFreeMap, with ambient crimson/amber traffic heat glows rendered *beneath* the road network so streets and labels stay sharp.
- **Road-Network Snapping**: Free Drive snaps GPS to the nearest drivable road via the OSRM Nearest API (cached offline), and active navigation snaps strictly along the route polyline so the vehicle puck stays on the road network.
- **Clean, Non-Overlapping HUD**: Launches directly into live Free Drive with a strict vertical layout (`Top bar` → bounded side controls → `Bottom stack` + `BottomDockSheet`) so controls and sheets never cover each other.
- **Dynamic Speed Limit & Sliding Red Speeding Card**: Displays the current road section's live speed limit from OpenStreetMap `maxspeed` tags (hidden when unknown). When exceeding the limit by at least your configured Settings threshold (`Limit`, `+3`, `+5`, or `+10` mph/km/h), a smaller red current-speed card slides smoothly upward from underneath the speed limit box.
- **Saved Home & Work Places**: Configure **Home** and **Work** right inside Settings (live address search or **Use Current Location**) and launch 1-tap navigation from the top buttons in Search (and Android Auto search).
- **Offline Maps & Persistence**:
  - Download local maps, roads, and speed limits with **Download This Area** (250 MB MapLibre ambient cache + downloadable regions + 50 MB OkHttp disk cache + atomic `filesDir` persistence for searches, routes, roadworks, user reports, road snaps, and speed limits).
  - Simple **Offline Only Mode** switch in Settings and compact `"Offline · Cached"` indicator on the map.
- **Android Auto Support**:
  - Renders the live dark MapLibre map, traffic glow, routes, and native dynamic speed limit / sliding red speeding card onto car radio head units via `VirtualDisplay` + `Presentation`.
  - Interactive map movement via `Action.PAN`, touch drag, fling, pinch-to-zoom, and `MapActionStrip` zoom/recenter buttons.
  - In-car keyboard/voice destination search (`SearchTemplate`), route alternatives (`RoutePreviewNavigationTemplate`), and roadworks list (`PlaceListNavigationTemplate`) with 1-tap reporting.
  - Shared app-scoped `NavViewModel` keeping phone and car display 100% synchronized.

## Data Sources

Zero API keys required. Powered by **OpenFreeMap**, **OpenStreetMap** (**Nominatim** geocoding & **Overpass** roadworks/speed limits), and **OSRM** routing & road snapping.

## Build & Test

Requires JDK 17+ and Android SDK (`compileSdk 35`, `minSdk 26`).

```bash
gradle testDebugUnitTest testReleaseUnitTest
gradle lintDebug
gradle assembleDebug
```

> **Note**: `settings.gradle.kts` uses Google's official Maven Central mirror (`https://maven-central.storage-download.googleapis.com/maven2/`).

## Installing on Android Auto (Debug Builds)

1. Download the APK from the [Releases](https://github.com/Lamaar639/clearway-android/releases) page and install it on your phone.
2. Open **Android Auto settings** on your phone → tap **Version** 10 times → open **Developer settings** → enable **Unknown sources**.
3. Connect your phone to your car radio head unit or the Android Auto Desktop Head Unit (DHU).
