# SmartShield — on-device SMS fraud detection

SmartShield is a privacy-oriented Android research prototype using a Spiking Neural Network (SNN) and rule-assisted SMS risk analysis. It uses the original trained checkpoint and runs without Internet access or an inference server.

## Features

- Paste an SMS and receive a **HIGH RISK**, **CAUTION**, or **LOWER RISK** verdict with warning reasons.
- Optional incoming-SMS monitoring with a privacy-preserving notification for high-risk messages. Monitoring is off by default and requires SMS and notification permissions.
- Offline inference using a portable JVM implementation of the trained SNN.
- Python CLI using the same model parameters and preprocessing.
- No SMS text is stored by SmartShield or sent to a server.

## Architecture

```text
SMS → text cleaning → TF-IDF (900) + URL/keyword/statistics (17)
    → fitted MinMax scaling → latency encoding (50 steps)
    → 917 → 128 → 2 SNN → spike counts + warning rules → risk verdict
```

The original notebook trains an SNN using snnTorch latency encoding and delayed subtractive LIF reset. The portable engine reconstructs this inference path from the supplied weights (beta 0.9, threshold 1). The preprocessing uses the notebook's ASCII cleaning, English stopwords, n-grams, IDF, extra features and fitted scaler.

This is a reconstructed inference implementation, not a newly trained model. The portable model export is pinned to the original checkpoint. The original experimental TorchScript/ONNX code used inconsistent feature dimensions/encoding and is superseded; older versions remain available in Git history.

## Repository layout

| Path | Purpose |
|---|---|
| `MyApplication/` | Single Android Gradle project (Kotlin/Compose UI and Java inference engine) |
| `MyApplication/app/src/main/assets/` | Portable weights, vocabulary and stopword lists |
| `Code/predict.py` | Python inference CLI |
| `Code/export_portable.py` | Export portable weights and preprocessing from trusted original artifacts |
| `Code/code.ipynb` | Historical model training and experiments |
| `tests/` | Python and JVM feature/inference parity tests |
| `snn_spam_model.pth`, `vectorizer.pkl`, `scaler.pkl` | Original fitted model artifacts |
| `uci`, `SMSSpamCollection`, `syn.csv`, `abhi.csv`, `readme` | Dataset files and original source/license notes |

## Run Android

Install Android Studio, JDK 21 and Android SDK Platform 36. Open **MyApplication** as the project root, sync Gradle and select a device/emulator running Android 7.0 (API 24) or later.

Or build from the repository root:

```powershell
cd MyApplication
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest
```

Linux/macOS: `./gradlew :app:assembleDebug :app:testDebugUnitTest`.

APK: `MyApplication/app/build/outputs/apk/debug/app-debug.apk`.

For the instrumentation test, connect an Android device/emulator and run `gradlew :app:connectedDebugAndroidTest` (use the platform-specific wrapper).

For manual analysis, no SMS permissions are necessary. For optional monitoring, turn on the switch and grant the permissions prompted by Android. Receiving SMS depends on device/installer restrictions and telephony support. SMS permissions are subject to app-store restrictions; the app is intended for personal/research testing, not approved for Play Store distribution.

## Run Python

From the repository root:

```bash
python -m venv .venv
# Windows PowerShell: .venv\Scripts\Activate.ps1
# Linux/macOS: source .venv/bin/activate
python -m pip install -r requirements.txt
python Code/predict.py --message "Can we meet tomorrow for lunch?"
python -m unittest discover -s tests -v
```

The parity test also requires Java 21 (source-file launcher). It compares feature vectors and exact output spike counts for representative messages. The optional export command requires the original trusted pickle files: install `requirements-export.txt`, then run `python Code/export_portable.py`. Never load pickle files from untrusted sources.

## Dataset and validation

The repository includes the UCI SMS Spam Collection (see `readme` for attribution and terms) and synthetic/custom examples for Indian fraud patterns. Dataset duplicates are retained for compatibility. The training notebook is historical and includes experimental cells; its reported training results are not a validated production accuracy claim.

- [x] Single Android source layout with integrated model assets.
- [x] Local Python and JVM inference smoke tests and cross-language parity checks.
- [x] Manual analysis interface and opt-in SMS notification implementation.
- [x] Android Gradle debug build and unit tests passed in [GitHub Actions](https://github.com/HPS03/SmartShield/actions/runs/51415620655); a debug APK is available in the run artifacts.
- [ ] On-device permissions, UI, SMS reception and notification verification.
- [ ] Independent held-out evaluation with deduplication; confirm exact equivalence to the original snnTorch inference on a larger corpus.

The risk labels are heuristic and spike counts are not calibrated probabilities. **LOWER RISK does not mean safe.** Never share OTPs, click unexpected links or make payments solely on the basis of a prediction.

## Team

- **Abhishek Kumar** — Team Lead
- **Hitesh Pratap Singh**

Built for the NIT Hackathon.
