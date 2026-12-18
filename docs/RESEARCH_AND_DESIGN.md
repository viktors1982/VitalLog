# VitalLog — Research, Physiology & Cryptographic Architecture

## 1. Market Positioning & Log Suite Synergy
- **Problem:** Commercial health recovery platforms (Whoop, Oura, Fitbit Premium) charge €70–€240/year recurring subscriptions while uploading raw autonomic and medical telemetry to proprietary clouds.
- **Solution:** VitalLog delivers a 100% offline (`0 INTERNET`), subscription-free Android native platform combining open Bluetooth SIG medical sensors, Android Health Connect local storage, VektorLog external-load synergy, and an AES-256-GCM encrypted medical vault.
- **Log Suite Architecture:**
  - **VektorLog (`com.vektorlog.gps`):** External mechanical/metabolic load (GPS tracks, Banister 42d CTL / 7d ATL / TSB / ACWR).
  - **VitalLog (`com.vitallog.health`):** Internal autonomic recovery (`ln(rMSSD)`, RHR, Sleep, SpO₂, Temperature, Blood Pressure, Lab Biomarkers, Medical Vault).
  - **LogHub (`com.loghub.suite`):** Central signed APK updater & installer so VitalLog stays permanently at `0 INTERNET` while receiving seamless updates on Android 12–16.

## 2. Open BLE GATT Medical Profiles Implemented
| Service UUID | Characteristic UUID(s) | Binary Spec Highlights |
|---|---|---|
| `0x180D` Heart Rate | `0x2A37`, `0x2A38` | 8/16-bit HR, sensor contact bits, Energy Expended, multi R-R intervals in `1/1024 s` ticks |
| `0x1822` Pulse Oximeter | `0x2A5E`, `0x2A5F` | IEEE-11073 16-bit SFLOAT SpO₂ & PR, PAI, motion & low-perfusion bitmasks |
| `0x1810` Blood Pressure | `0x2A35` | SFLOAT Sys/Dia/MAP, mmHg or kPa (`× 7.5006168`), pulse rate, irregular pulse flag |
| `0x181D` Weight Scale | `0x2A9D` | SI (`0.005 kg`) & Imperial (`0.01 lb → kg`), BMI (`0.1`), height (`0.001 m` / `0.1 in`) |
| `0x1809` Health Thermometer | `0x2A1C` | IEEE-11073 32-bit FLOAT °C or °F (`(f-32)*5/9`), body site enum |
| `0x180F` Battery | `0x2A19` | uint8 battery percentage |

## 3. HRV Signal Processing & Readiness Science
1. **Artifact Correction:** Two-stage Lipponen-style filter rejecting `<280 ms` or `>2200 ms` and `>20%` local 5-beat median jumps with linear neighbor interpolation.
2. **Time & Non-Linear Domain:** rMSSD, `ln(rMSSD)`, SDNN, SDSD, pNN50/pNN20, HRV Triangular Index (7.8125 ms bins), Baevsky Stress Index (50 ms bins), Poincaré `SD1 = SDSD/√2`, `SD2 = √(2·SDNN² - 0.5·SDSD²)`, and short-term **DFA-α1** (`n = 4..16` OLS detrended log-log scaling slope).
3. **Frequency Domain:** Uniform `4 Hz` linear resampling → linear detrend → Hann window → Cooley-Tukey Radix-2 FFT → one-sided PSD (`ms²/Hz`) → trapezoidal integration of VLF (`0.0033–0.04 Hz`), LF (`0.04–0.15 Hz`), HF (`0.15–0.40 Hz`) + ECG-Derived Respiration (EDR).
4. **Personal Baseline & Coupling:** 60-day rolling `ln(rMSSD)` mean, SD, ±0.5 SD Smallest Worthwhile Change (SWC), 7-day CV%, multi-marker Illness Radar, and 2D VektorLog ACWR × HRV Z-Score coupling quadrant + lag 0/1/2 Pearson correlation.

## 4. Cryptography & Hardening
- **Encrypted Backup Vault (`.vitalvault.json`):** `PBKDF2WithHmacSHA256` (120,000 iterations, 16B SecureRandom salt) → 256-bit AES-GCM (12B IV, 128-bit auth tag, AAD header binding) over GZIP-compressed JSON with 64 MB decompression ceiling and key-byte zeroization.
- **Tamper-Evident Clinical Record Chain:** Sequential SHA-256 hash chain linking every `MedicalVaultItemEntity` to its predecessor starting from the genesis hash.
- **App Lock & Screen Shield:** Salted PBKDF2 PIN verification (constant-time `MessageDigest.isEqual`, exponential cooldown after 5 failures) + `WindowManager.LayoutParams.FLAG_SECURE` enabled by default.
