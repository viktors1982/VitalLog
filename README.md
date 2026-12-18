# VitalLog — Local-First Biometrics, HRV Recovery & Encrypted Medical Vault

**Zero subscriptions · Zero cloud · 0 `INTERNET` permission · 31 Integrated Clinical & Athletic Features · Teal `#14B8A6` OLED Pure Black · Direct Synergy with VektorLog & FlightLog · Native Android Health Connect · Open BLE GATT Medical Profiles · LogHub Auto-Updater**

[English](#english) · [Latviešu](#latviešu) · [Research & Architecture](docs/RESEARCH_AND_DESIGN.md) · [Privacy Policy](PRIVACY.md)

> Native Android application built with **Kotlin 2.0**, **Jetpack Compose (Material 3 + OLED Pure Black `#000000` + Teal `#14B8A6`)**, **Room SQLite (WAL mode + schema export)**, **AndroidX Health Connect (`1.1.0`)**, **Jetpack Glance**, **DataStore**, and **WorkManager**. Targeting **Android 16 (`compileSdk / targetSdk 36`)** with compatibility down to **Android 8.0 (API 26)**, English default UI with full **Latvian (`lv`)** localization.

---

## English

### Why VitalLog?
Modern health wearables lock your own physiology behind €70–€240/year subscriptions (Whoop, Oura, Fitbit Premium) and ship intimate medical data to cloud servers. **VitalLog** puts clinical-grade biometrics, HRV recovery science, and an encrypted medical safe 100% locally on your Android device — with **zero `INTERNET` permission** enforced at manifest merge, runtime `PackageManager` audit, and CI build time.

### 31 Integrated Clinical & Athletic Features

#### Open BLE GATT Medical Sensor Lab (Zero Vendor Lock-In)
1. **BLE Heart Rate & Beat-to-Beat R-R (`0x180D` / `0x2A37`, `0x2A38`, `0x180F`)** — Polar H10, Garmin HRM, Coospo, Wahoo straps with 8/16-bit HR, contact flags, body location, battery %, and `1/1024 s` R-R interval decoding.
2. **BLE Pulse Oximeter (`0x1822` / `0x2A5E`, `0x2A5F`)** — spot-check & continuous IEEE-11073 SFLOAT SpO₂, Pulse Rate, Pulse Amplitude Index (PAI), motion artifact & low-perfusion bitmasks.
3. **BLE Blood Pressure Monitor (`0x1810` / `0x2A35`)** — mmHg & kPa auto-conversion, Systolic/Diastolic/MAP, pulse rate, cuff-fit, body movement, and irregular pulse (AFib indicator) flag.
4. **BLE Weight Scale (`0x181D` / `0x2A9D`)** — SI (`0.005 kg`) & Imperial (`0.01 lb → kg`), BMI, and height decoding.
5. **BLE Health Thermometer (`0x1809` / `0x2A1C`)** — IEEE-11073 32-bit FLOAT °C/°F auto-conversion + measurement site type.
6. **Built-In Clinical Signal Simulator** — deterministic multi-profile BLE telemetry & RSA-modulated R-R synthesizer so you can test live HRV, Poincaré geometry, FFT, and orthostatic protocols immediately without hardware.

#### Clinical HRV, Autonomic Stress & Biofeedback Lab
7. **Two-Stage Ectopic/Artifact Filter & `A+`–`D` Signal Quality Grader** — physiological bounds (`280–2200 ms`) + 13-beat centered median quotient (`>20%` jump rejection) + linear interpolation + live R-R Tachogram Canvas highlighting corrected beats.
8. **Comprehensive Time-Domain HRV + Baevsky Stress Index (SI)** — rMSSD, `ln(rMSSD)`, SDNN, SDSD, pNN50, pNN20, HRV Triangular Index (`7.8125 ms` bins), and Baevsky SI (`50 ms` bins).
9. **Non-Linear Poincaré SD1 / SD2 Geometry Canvas** — Kubios-grade SD1/SD2 scatter ellipse, `SD1/SD2` ratio, and ellipse area (`ms²`).
10. **Short-Term DFA-α1 (`n = 4..16`) & Live Aerobic Threshold Zone** — Detrended Fluctuation Analysis classifying Aerobic Base (`≥0.75`, Z1–Z2), VT1–VT2 Threshold (`0.50–0.75`), and Anaerobic/Fatigue (`<0.50`).
11. **4 Hz Radix-2 FFT Autonomic Spectrum & ECG-Derived Respiration (EDR)** — uniform 4 Hz resampling, linear detrend, Hann window, pure-Kotlin Cooley-Tukey FFT (`VLF / LF / HF`, `LF/HF`, `LFnu / HFnu`) + respiratory rate estimation.
12. **Resonance Breathing Biofeedback Pacer & Live RSA Coherence (0–100)** — animated circle pacer (`0.1 Hz / 6 bpm`, `5.5 bpm`, Box `4-4-4-4`, `4-7-8`) with live spectral RSA coherence scoring.
13. **Interactive Orthostatic Autonomic Stress Test (Supine → Standing)** — guided 2-step Supine→Standing capture calculating `ΔHR`, `Δln(rMSSD)`, and autonomic classification (Balanced Recovery / Moderate Fatigue / Sympathetic Overreach / Parasympathetic Saturation).

#### Recovery Readiness, VektorLog & FlightLog Synergy, and Local Health Connect
14. **60-Day Personal Baseline (`ln(rMSSD)` ±0.5 SD SWC, 7-Day CV%) & Vital Readiness Score (0–100)** — transparent multi-factor breakdown (HRV, RHR, Sleep, Load, SpO₂/Temp) rendered in an OLED ring gauge.
15. **Autonomic Vital Battery Energy Reserve (0–100%)** — daily energy envelope combining readiness, 14-day sleep debt, VektorLog TSB form balance, and Baevsky Stress Index.
16. **Multi-Marker Illness / Symptom Early-Warning Radar** — cross-checks HRV suppression (`z ≤ -1.25`), RHR spike (`+4.5 bpm`), fever/temperature rise, SpO₂ desaturation, and 7-day HRV CV% instability, with automatic **48h Post-Flight Cabin Hypoxia Confounder** tagging when recent air travel is present.
17. **Direct Offline VektorLog Synergy (JSON & Encrypted `.vlvault.json`)** — imports VektorLog backups AND transparently decrypts VektorLog AES-256-GCM vaults offline, computing Banister 42d CTL / 7d ATL / TSB / ACWR, 2D Autonomic-Load Coupling Quadrant, Daily Training Prescriptions, and Lag 0/1/2 Load→HRV Pearson Correlations.
18. **Direct Offline FlightLog → VitalLog Aviation Physiology Synergy (`FlightLogBackup` v1 JSON + 1-Tap Demo)** — imports FlightLog local backups offline (0 Internet) and persists flight exposures locally in Room SQLite (`v2` migration) to deliver:
    - **Ionizing Cosmic Radiation Cumulative Ledger**: rolling 12-month & lifetime dose (`µSv` / `mSv`) benchmarked against ICRP public (`1.0 mSv/yr`) and aircrew (`20 mSv/yr`) annual limits in the Synergy Card, Medical Vault, and Doctor Report.
    - **Circadian Phase-Shift / Jet-Lag Recovery Window**: models eastward phase advance (`~1.0 d/h`) vs westward phase delay (`~0.7 d/h`) adjustment windows and annotates Readiness & Sleep Analytics with remaining adaptation time and light-timing guidance.
    - **48h Post-Flight Cabin Hypoxia / Travel Stress Confounder**: flags flights with cabin altitude `≥ 1500 m`, cabin pressure `≤ 850 hPa`, or duration `≥ 2 h` within 48h of landing inside Illness Radar so post-flight HRV dips or elevated RHR are not falsely flagged as acute illness (while preserving alerts for real fever or critical SpO₂).
19. **Bidirectional On-Device Android Health Connect (`1.1.0`) + Background `WorkManager`** — local sync (Android 9–16, zero internet) for HRV, RHR, SpO₂, BP, Weight, Temp, Sleep Stages, Respiratory Rate, and Exercise Sessions.

#### Clinical Biometrics, Cardio Fitness & Sleep Architecture
20. **Clinical Blood Pressure Suite** — ACC/AHA staging (Hypotension through Hypertensive Crisis), MAP, Pulse Pressure, Rate-Pressure Product (RPP), 7-day & AM/PM averages, irregular pulse 30d counter, and dual-line trend chart.
21. **Body Composition & Metabolic Engine** — 7-day Weight EWMA smoothing vs daily raw noise, BMI classification, and Mifflin-St Jeor BMR / Light & Moderate TDEE.
22. **Cardio Fitness (Uth-Sørensen VO₂max) & Personalized Karvonen HR Training Zones (Z1–Z5)** — Tanaka `HRmax` (`208 - 0.7 × age`), VO₂max fitness tier, and 5 Heart Rate Reserve training zones from your personal Resting HR.
23. **Sleep Architecture, 14-Day Cumulative Sleep Debt & Circadian Optimal Bedtime / Caffeine Cutoff** — Deep/REM/Light/Awake stacked chart, sleep efficiency scoring, bedtime regularity (0–100), personal circadian optimal bedtime + 8h caffeine cutoff window, and active FlightLog jet-lag recovery overlay.

#### Encrypted Medical Vault, Labs & Clinical Portability
24. **26 Clinical Lab Biomarkers with Sex-Specific Ranges, Panel Filters & Longitudinal Deltas (`Δ`)** — Metabolic, Lipids, Inflammation, Iron/Blood, Vitamins, Thyroid, Renal, Liver, Electrolytes, and Hormones with Optimal/Borderline/Low/High/Critical flags.
25. **Derived Cardiometabolic Clinical Ratios Engine** — automatically computes **HOMA-IR**, **TG/HDL-C**, **Non-HDL Cholesterol**, **TC/HDL-C**, and **AST/ALT (De Ritis)** whenever matching labs are logged.
26. **Medications & Supplements Adherence Tracker** — active/paused schedules, Taken/Skipped logging, and 7-day adherence % tracking.
27. **Hardware-Backed Android Keystore At-Rest Field Encryption + SHA-256 Tamper-Evident Record Hash Chain** — AES-256-GCM encryption of Medical Vault rows in Room SQLite plus sequential length-prefixed SHA-256 hash chain with atomic re-seal on deletion.
28. **Zero-Cloud Encrypted Medical Vault Backup/Restore (`.vitalvault.json`)** — PBKDF2-HMAC-SHA256 (120k iterations) + AES-256-GCM (v2 header-bound AAD) + GZIP (64 MB zip-bomb guard) + idempotent deduplicated restore across all 9 Room tables.
29. **Salted PBKDF2 PIN App Lock, Exponential Brute-Force Cooldown, `FLAG_SECURE` Shield & 7-Check Offline Privacy Audit (0–100)** — zero-flash OLED boot shield, configurable background auto-lock timeout, and runtime zero-internet verification.
30. **Emergency ICE Medical Card & One-Tap Clinical Exports** — Doctor Visit Markdown Summary, standards-aligned **FHIR R4 Bundle JSON** (with LOINC BP panel coding), and formula-injection-safe **CSV**.
31. **Jetpack Glance OLED Home Widget + LogHub Zero-Internet Suite Updater + EN/LV Live Localization & OLED/Midnight/High-Contrast Themes**.

### Building & Testing
```bash
./gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease
```

---

## Latviešu

**VitalLog** ir 100% lokāla, bez-abonementu Android veselības tehnoloģiju, biometrijas, HRV atjaunošanās un šifrēta medicīnas seifa lietotne ar **0 `INTERNET` atļauju**, **Teal `#14B8A6` OLED** dizainu, tiešu sinerģiju ar **VektorLog** un **FlightLog** un automātiskiem atjauninājumiem caur **LogHub** (**31 integrēta klīniskā un sporta funkcija**):

1. **BLE Pulsa un R-R intervālu profils (`0x180D`)** — Polar H10, Garmin HRM, Coospo, Wahoo siksnas (`1/1024 s` R-R precizitāte).
2. **BLE Pulsa oksimetrs (`0x1822`)** — IEEE-11073 SFLOAT SpO₂, pulss, PAI, kustību un zemas perfūzijas karogi.
3. **BLE Asinsspiediena mērītājs (`0x1810`)** — mmHg/kPa konversija, MAP un neregulāra pulsa (AFib) indikators.
4. **BLE Viedie svari (`0x181D`)** — kg/lb konversija, BMI un augums.
5. **BLE Medicīnas termometrs (`0x1809`)** — IEEE-11073 FLOAT32 °C/°F un mērījuma vieta.
6. **Iebūvēts klīniskā signāla simulators** — pilnvērtīga HRV, Puankarē, FFT un ortostatiskā testa izpēte arī bez fiziskiem sensoriem.
7. **Divpakāpju ektopisko/artefaktu R-R filtrs un `A+`–`D` kvalitātes vērtējums** + tiešraides R-R tahogramma.
8. **Laika domēna HRV + Baevska stresa indekss (SI)** — rMSSD, `ln(rMSSD)`, SDNN, SDSD, pNN50, pNN20, HTI un Baevska SI.
9. **Puankarē SD1 / SD2 elipses ģeometrija** — vizuāla elipse, SD1/SD2 attiecība un laukums.
10. **Īstermiņa DFA-α1 (`n = 4..16`) un tiešraides aerobā sliekšņa zona** — Z1–Z2 bāze (`≥0.75`), VT1–VT2 slieksnis (`0.50–0.75`), anaerobā/noguruma zona (`<0.50`).
11. **4 Hz Radix-2 FFT autonomais spektrs un EDR elpošanas ātrums** — VLF/LF/HF jaudas, LF/HF, LFnu/HFnu un EKG-atvasinātā elpošana.
12. **Rezonanses elpošanas treneris ar tiešraides RSA koherenci (0–100)** — 6/min, 5.5/min, Box 4-4-4-4 un 4-7-8 režīmi.
13. **Interaktīvs ortostatiskais autonomā stresa tests (Guļus → Stāvus)** — `ΔHR`, `Δln(rMSSD)` un pārslodzes diagnostika.
14. **60 dienu personīgā bāzes līnija (`ln(rMSSD)` ±0.5 SD SWC, 7d CV%) un Vital Gatavības indekss (0–100)**.
15. **Autonomās enerģijas "Vital Baterija" (0–100%)** — apvieno gatavību, miega parādu, VektorLog TSB formu un Baevska stresa indeksu.
16. **Daudzmarķieru slimības / stresa agrīnās brīdināšanas radars** — HRV kritums, RHR kāpums, temperatūra, SpO₂ un 7d CV% nestabilitāte.
17. **Tieša bezsaistes sinerģija ar VektorLog** — importē `.json` un šifrētos `.vlvault.json` seifus, aprēķina 42d CTL / 7d ATL / TSB / ACWR, 2D kvadrantu, treniņu rekomendācijas un Lag 0/1/2 korelācijas.
18. **Tieša bezsaistes `FlightLog → VitalLog` aviācijas fizioloģijas sinerģija (`FlightLogBackup` v1 JSON + 1 pieskāriena demo)** — jonizējošās kosmiskās radiācijas uzskaite (12m un kopējā `µSv`/`mSv` pret ICRP 1 mSv/g un apkalpes 20 mSv/g limitu Medicīnas seifā), cirkadiānās laika joslu adaptācijas logs (`~1,0 d/h` uz austrumiem, `~0,7 d/h` uz rietumiem) Miega un Gatavības skatā, un **48h pēclidojuma kabīnes hipoksijas faktors** slimības radarā, lai pēclidojuma HRV/RHR svārstības netiktu kļūdaini atzīmētas kā akūta slimība.
19. **Divvirzienu lokālais Android Health Connect (`1.1.0`) + `WorkManager` fona sinhronizācija** bez interneta un mākoņa.
20. **Klīniskais asinsspiediena modulis** — ACC/AHA stadijas, MAP, pulsa spiediens, RPP, 7d un rīta/vakara (AM/PM) vidējie rādītāji, neregulāra pulsa uzskaite.
21. **Ķermeņa kompozīcija un metabolisms** — 7 dienu svara EWMA izlīdzināšana, BMI un Mifflin-St Jeor BMR/TDEE.
22. **Kardio fiziskā forma (Uth-Sørensen VO₂max) un personalizētas Karvonena pulsa zonas (Z1–Z5)** no vecuma un miera pulsa.
23. **Miega arhitektūra, 14 dienu miega parāds, cirkadiānais gulētiešanas / kofeīna logs un aktīvā FlightLog laika joslu atjaunošanās indikācija**.
24. **26 klīniskie analīžu biomarķieri ar dzimumspecifiskām normām, paneļu filtriem un dinamikas deltu (`Δ`)**.
25. **Automātiski kardiometabolie indeksi** — **HOMA-IR**, **TG/HDL-C**, **Non-HDL**, **TC/HDL-C** un **AST/ALT (De Ritis)**.
26. **Medikamentu un uztura bagātinātāju lietošanas uzskaite** — iedzerts/izlaists, pauze/atsākšana un 7 dienu līdzestības %.
27. **Aparatūras Android Keystore šifrēšana miera stāvoklī + SHA-256 pret-viltošanas klīnisko ierakstu ķēde**.
28. **Šifrētas bez-mākoņa `.vitalvault.json` kopijas un atjaunošana** (PBKDF2 120k + AES-256-GCM + GZIP ar deduplikāciju visās 9 tabulās).
29. **Sālīts PBKDF2 PIN bloķētājs, eksponenciāla aizture, `FLAG_SECURE` ekrānuzņēmumu aizsardzība un 7 punktu privātuma audits (0–100)**.
30. **Ārkārtas ICE medicīnas karte un eksports ārstam** — Markdown pārskats, **FHIR R4 Bundle JSON** (ar LOINC) un drošs **CSV**.
31. **Jetpack Glance OLED sākuma ekrāna logrīks, tieša LogHub atjauninājumu integrācija, EN/LV valodu pārslēgšana un OLED/High-Contrast motīvi**.
