# skyfury

SkyFury Android game.

**Author:** Vinoth Kumar Govindaraji — AWS / Data / AI Architect, Brampton, Ontario
**Tech stack:** Kotlin, Android, Canvas

## Architecture
See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for the architecture diagram and layer breakdown.

```mermaid
flowchart LR
    User --> UI --> Logic[Business Logic] --> Data[(Data Layer)]
```

## Build / Run
Open in Android Studio (Kotlin apps) or run `flutter pub get && flutter run` (Flutter apps).
