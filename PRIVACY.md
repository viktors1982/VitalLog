# VitalLog Privacy Policy & Zero-Internet Guarantee

**Effective Date:** 2026  
**Package ID:** `com.vitallog.health`

## 1. Zero Network Access (`0 INTERNET`)
VitalLog **does not declare `android.permission.INTERNET` or `android.permission.ACCESS_NETWORK_STATE`**. Both permissions are explicitly stripped via `tools:node="remove"` in `AndroidManifest.xml`, verified dynamically inside the app's 7-Check Security Audit, and enforced in CI on every merged manifest.

VitalLog cannot transmit telemetry, analytics, crash reports, advertisements, or health records to any server.

## 2. Local On-Device Storage
All HRV sessions, R-R intervals, blood pressure, SpO₂, weight, temperature, sleep logs, VektorLog training loads, lab biomarkers, medications, and clinical vault notes are stored exclusively in an app-private Room SQLite database (`allowBackup="false"`, excluded from Android cloud backup and device-to-device transfer).

## 3. Android Health Connect
When you explicitly grant permissions, VitalLog reads and writes health records solely through Android's **local on-device Health Connect store** (`androidx.health.connect`). Data read from Health Connect is processed entirely on-device to compute your personal baseline, readiness score, and VektorLog recovery coupling. It is never shared with third parties.

## 4. Bluetooth LE Medical Sensors
Bluetooth permissions (`BLUETOOTH_SCAN` with `neverForLocation`, `BLUETOOTH_CONNECT`) are used strictly to discover and stream readings from standard Bluetooth SIG medical peripherals (`0x180D`, `0x1822`, `0x1810`, `0x181D`, `0x1809`) directly into your local database.

## 5. User-Controlled Encrypted Exports
Data leaves VitalLog only when you explicitly tap an export action (e.g., AES-256-GCM + PBKDF2-SHA256 encrypted `.vitalvault.json`, Physician Visit Markdown summary, FHIR R4 Bundle, or CSV) via the Android system share sheet.
