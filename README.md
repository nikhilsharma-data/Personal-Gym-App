# Gym Companion

Offline-first Android fitness and strength training companion built with Kotlin, Jetpack Compose, Material 3, Room, and optional Firebase AI Logic coaching insights.

> **Public Repository Notice**
>
> This repository (`nikhilsharma-data/Personal-Gym-App`) is **public**.
> - **Never** commit API keys, signing keystores (`*.jks`, `*.keystore`), `.env`, `app/google-services.json`, or `app/src/main/res/values/firebase_applet_config.xml`.
> - **Never** commit personal health measurements, workout logs, or real medical notes into source code or seed files. All built-in seed data uses neutral sample defaults anchored dynamically to the current week and can be edited or cleared in-app.

## Core Capabilities

- **Atomic Local Persistence (Room v3)**: All workouts, sets, body measurements, readiness check-ins, and training blocks are stored locally on-device with explicit non-destructive migrations (`MIGRATION_1_2`, `MIGRATION_2_3`), versioned schema files under `app/schemas/`, and Room `@Transaction` wrappers for exercise swaps, training-block creation, and backup restores.
- **Deterministic Progression Engine**:
  - Weighted double-progression grouped strictly by `(exerciseId, equipmentUsed)` with verified RIR, readiness sorting, 2-session confirmation, and isolated-dip vs. repeated-regression detection.
  - Counterweight-assisted pull-up logic (reducing stack assistance = progression).
  - Dedicated **bodyweight exercise progression** (push-ups, pull-ups, bodyweight squats, etc.) recommending leverage/variation upgrades or modest external load after verified mastery.
  - Dedicated **timed exercise progression** (planks, carries, and cardio duration).
- **Safe Exercise Substitution**: Enforces strict movement-pattern compatibility, respects unavailable gym equipment, and honors normalized user exercise restrictions (`exercisesToAvoid`).
- **Accurate Analytics**:
  - Weekly direct (1.0×) vs. fractional indirect (0.5×) muscle-group volume without inflating leg resistance volume with cardio.
  - Explicit `CardioActivityType` (`Running`, `Walking`, `Cycling`, `Other`) so running pace only uses valid `Running` records.
  - Body weight, waist, push-up, pull-up, bodyweight squat, plank, 1.6 km, and 5 km trend charts.
- **JSON & CSV Backup / Restore**: Full versioned JSON export/restore with referential-integrity validation and CSV workout history export.
- **Optional Cloud AI Coaching**: Uses Firebase AI Logic when configured locally; degrades gracefully offline without crashing when Firebase config files are omitted.

## Local Setup

### 1. Offline Mode (Zero Secrets Required)
You can build, test, and use all workout logging, progression, analytics, exercise library, and backup/restore features without any Firebase configuration.

### 2. Optional Firebase AI Logic Setup
Copy the template files and fill in your own Firebase project values (both files are gitignored):
- `app/google-services.json.example` → `app/google-services.json`
- `app/firebase_applet_config.xml.example` → `app/src/main/res/values/firebase_applet_config.xml`
- `.env.example` → `.env` (optional local environment variables)

### 3. Build & Run Tests
```bash
# Debug APK build
gradle :app:assembleDebug

# Unit & Robolectric integration tests
gradle :app:testDebugUnitTest

# Optional: specify a local Robolectric dependency cache directory
gradle :app:testDebugUnitTest -Probolectric.dependency.dir=/path/to/android-all-instrumented

# Release build (requires release signing environment variables / keystore)
gradle :app:assembleRelease
```
