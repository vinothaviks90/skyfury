# skyfury — Architecture

SkyFury Android game. Built by Vinoth Kumar Govindaraji.

## Tech stack
Kotlin, Android, Canvas

## Architecture diagram
```mermaid
flowchart TD
    UI[UI Layer - Screens / Compose] --> VM[ViewModel / State]
    VM --> REPO[Repository Layer]
    REPO --> LOCAL[(Local Storage - Room / SharedPrefs / Files)]
    REPO --> API[Network / Backend API]
    API --> EXT[External Services]
    VM --> UI
```

## Layers
- **UI**: screens, navigation, user interaction
- **State/ViewModel**: business logic, state management
- **Repository**: single source of truth, data access
- **Data**: local persistence and/or remote API

## Data flow
User action -> UI -> ViewModel -> Repository -> Local/API -> state update -> UI recomposes.
