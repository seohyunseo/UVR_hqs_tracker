# Holistic Quantified-Self (HQS) Tracker

HQS Tracker is a data-collection toolkit for lifelogging experiments. It consists of two independent Android apps:

| Part | Device | Purpose |
| --- | --- | --- |
| **Phone Tracker** (`Phone/`) | Android smartphone | Passively logs physical activity, app usage and call activity into a local database, and backs it up daily to Firebase. |
| **Watch Tracker** (`Watch/`) | Wear OS smartwatch (e.g. Galaxy Watch) | Streams heart rate, activity state and microphone audio in real time to a Python server. |

The two apps do not depend on each other and can be built, installed and used separately.

---

## Repository Structure

```
HQS-exp/
├── Phone/                      # Smartphone tracker (Android Studio project)
│   └── app/src/main/java/com/uvr/hqs_phone/
│       ├── data/               # Room database (LifelogEntity, Dao, Database), user preferences
│       ├── service/            # Foreground service and trackers (physical, digital, social)
│       ├── sync/               # Daily Firebase upload (WorkManager + SyncManager)
│       ├── export/             # CSV export
│       ├── ui/                 # Jetpack Compose screens and ViewModel
│       └── util/               # Time utilities (KST)
│
└── Watch/
    ├── WatchSensor/            # Smartwatch tracker (Wear OS, Android Studio project)
    │   └── app/src/main/java/com/uvr/watchsensor/
    │       ├── sensor/         # Heart rate, activity recognition, audio capture, foreground service
    │       ├── network/        # WebSocket client
    │       └── presentation/   # Wear Compose screens and ViewModel
    ├── server.py               # Python WebSocket broker
    ├── vad_processor.py        # Voice activity detection (WebRTC VAD)
    └── architecture_guide.md   # Detailed watch/server architecture notes
```

---

## Phone Tracker

**Package:** `com.uvr.hqs_phone` · **minSdk:** 29 · **targetSdk:** 35 · Kotlin + Jetpack Compose

### What it collects

| Category | Items | Source |
| --- | --- | --- |
| `PHYSICAL` | Human activities (e.g. WALKING, RUNNING) | Activity Recognition transitions |
| `DIGITAL` | Foreground app usage (package name) | `UsageStatsManager` events |
| `SOCIAL` | Call logs | Call log content observer |

SMS logging is not implemented yet.

Every record is stored in a local Room table (`lifelog`) with these fields:

| Field | Description |
| --- | --- |
| `date` | `YYYY-MM-DD` (KST) |
| `category` | `PHYSICAL`, `DIGITAL` or `SOCIAL` |
| `name` | Activity name or app package, e.g. `WALKING`, `com.instagram.android` |
| `startTime` / `endTime` | Epoch milliseconds |
| `duration` | `endTime - startTime` in ms |
| `isSynced` | Whether the record has been uploaded to Firebase |

### How it works

1. On first launch, the onboarding screen asks for permissions and a **participant ID** (e.g. `P01`).
2. `DataCollectionService` runs as a foreground service and starts the trackers. It is restarted after reboot by `BootReceiver`.
3. `DailySyncWorker` (WorkManager) exports unsynced records to CSV and uploads them to Firebase Storage at `backups/{participantId}/Daily_Log_{date}.csv`.
4. Data can also be exported manually to a CSV file from the app.

### Required permissions

Activity recognition, usage access, call log, contacts, phone state, notifications, battery-optimization exemption, internet, and boot completed.

### Firebase setup

The app uses Firebase (Firestore / Storage), but `google-services.json` is not included in this repository. Register the app in your Firebase project (package `com.uvr.hqs_phone`) and place the downloaded `google-services.json` in `Phone/app/`. See [Phone/Readme.md](Phone/Readme.md) for further notes (written in Korean).

### Build

1. Open the `Phone/` folder in Android Studio.
2. Sync Gradle and run the `app` module on a device (Android 10+).

---

## Watch Tracker

**Package:** `com.uvr.watchsensor` · **minSdk:** 33 (Wear OS 4+) · **targetSdk:** 35 · Kotlin + Compose for Wear OS

### What it collects

| Data source | API | Output |
| --- | --- | --- |
| Heart rate | Google Health Services | BPM, continuous |
| Activity | Google Play Services Activity Recognition | `STILL`, `WALKING`, `RUNNING` transitions |
| Audio | `AudioRecord` | 16 kHz, 16-bit mono PCM, Base64-encoded |

Each data source can be toggled on the app's streaming screen.

### Data flow

```mermaid
graph LR
    A[Watch app] -->|JSON over WebSocket| B[Python server]
    B -->|VAD on audio| B
    B -->|JSON over WebSocket| C[Client, e.g. Unity]
```

- The watch connects to the server (`ws://<ip>:<port>`) and identifies itself with a `watch_hello` message.
- `heart_rate` and `activity` messages are forwarded unchanged to other clients.
- `audio` messages are processed by WebRTC VAD, and clients receive `{"type": "vad", "is_speaking": true|false}`.
- `SensorForegroundService` keeps streaming alive when the screen is off.

### Run the server

```bash
cd Watch
pip install websockets webrtcvad
python server.py          # listens on 0.0.0.0:8765
```

Then enter the server PC's IP address and port in the watch app. The watch and the server must be on the same network.

### Build

1. Open `Watch/WatchSensor/` in Android Studio.
2. Run the `app` module on a Wear OS 4+ device or emulator.

### Required permissions

Body sensors (including background), heart-rate health data, activity recognition, microphone, notifications, foreground service, wake lock, and internet.

For a deeper explanation (including how to replace WebSocket with another protocol), see [Watch/architecture_guide.md](Watch/architecture_guide.md).

---

## Tech Stack

- **Languages:** Kotlin, Python
- **Android:** Jetpack Compose (Material 3 / Wear Compose), Room, WorkManager, DataStore, Kotlin Coroutines, Google Play Services, Health Services
- **Backend / Cloud:** Firebase (Phone), `websockets` + `webrtcvad` (Watch server)
- **Build:** Gradle (Kotlin DSL)

---

## Acknowledgement

This work was supported by Institute of Information & communications Technology Planning & Evaluation(IITP) grant funded by the Korea government(MSIT) (RS-2019-II191270, WISE AR UI/UX Platform Development for Smartglasses)

---

