# Outward Verification Pro — 100% Offline Android APK

Native Android wrapper featuring:
- **100% Offline ML Kit Barcode Scanner + CameraX** (bundled model inside APK; works in zero-signal backrooms with Torch & Flip controls)
- **Zero-CDN Built-in `.xlsx` & `.csv` Reader** (duplicate barcode quantity summing, multi-sheet support, persistent IndexedDB storage)
- **Native Downloads Export & WhatsApp/Email Share Sheet** for Reconciliation, Discrepancy, and Audit Log CSVs
- **Handheld Bluetooth/USB Gun Mode** + **4-State Color & Audio Alerts** (Green Match, Amber Excess, Yellow Wrong Size, Red No Match)

## How to Build the `.apk` Free on GitHub (2 Minutes, No Android Studio)

1. Go to [github.com/new](https://github.com/new) and create a new repository (Private or Public).
2. Unzip this project ZIP on your PC.
3. Push all files (including the `.github` folder!) to the repository:
   - **Option A (Git CLI — Recommended):**
     ```bash
     git init
     git add .
     git commit -m "Initial build"
     git branch -M main
     git remote add origin https://github.com/<YOUR_USERNAME>/<YOUR_REPO>.git
     git push -u origin main
     ```
   - **Option B (GitHub Web UI):** Click **uploading an existing file**, make sure hidden folders (`.github`) are visible in your file explorer, drag ALL files & folders into the browser, and click **Commit changes**.
4. Open the **Actions** tab in your GitHub repository.
5. Click the running workflow **Build Offline Android APK** (~2 minutes).
6. Once green, scroll to **Artifacts** and download **`OutwardVerification-Offline-APK`**.
7. Unzip it, transfer `OutwardVerification-Offline.apk` to your Android phone, and tap to install (enable *Install unknown apps* if prompted).
