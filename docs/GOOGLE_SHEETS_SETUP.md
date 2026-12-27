# SENA-BAR v2.0 — Google Drive & Google Sheets Setup (5 Minutes, Free, Zero Firebase)

**SENA-BAR v2.0** works **100% offline out-of-the-box** using its local Room SQLite database (v2 with non-destructive `MIGRATION_1_2`) and CSV backups.
To enable **automatic, deduplicated cloud backup and multi-tab syncing to a bar, restaurant, or hotel owner's Google Drive / Google Sheets**, create one free Google Cloud Android OAuth 2.0 Client ID for your APK signing key (no Firebase project or billing card needed).

## Step 1: Get Your APK Signing SHA-1 Fingerprint
From PowerShell on your Windows machine:
```powershell
& "C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe" -list -v -keystore "$env:USERPROFILE\.android\debug.keystore" -alias androiddebugkey -storepass android -keypass android
```
*(For production deployments across multiple bar/restaurant/hotel venues, create a dedicated release keystore and use its SHA-1 instead.)*

## Step 2: Enable Google Drive & Google Sheets APIs
1. Open [Google Cloud Console](https://console.cloud.google.com/) and create a project (e.g., `SenaBar-POS`).
2. Go to **APIs & Services -> Library** and enable:
   - **Google Drive API**
   - **Google Sheets API**

## Step 3: Configure OAuth Consent Screen
1. Go to **APIs & Services -> OAuth consent screen** (Google Auth Platform).
2. Choose **External** (so each venue owner can sign in with their own `@gmail.com` or Google Workspace account).
3. Add scopes:
   - `https://www.googleapis.com/auth/drive.file`
   - `https://www.googleapis.com/auth/spreadsheets`
   - `https://www.googleapis.com/auth/userinfo.email`
4. While in Testing mode, add each venue owner's Gmail address under **Test Users** (up to 100 venues immediately without verification), or submit for verification when scaling further.

## Step 4: Create Android OAuth 2.0 Client ID
1. Go to **APIs & Services -> Credentials -> Create Credentials -> OAuth client ID**.
2. Application type: **Android**.
3. Package name: `com.senabar.pos` *(kept identical to v1.2 so existing OAuth clients remain compatible)*
4. SHA-1 certificate fingerprint: paste the SHA-1 from Step 1.
5. Click **Create** — Google Play Services automatically matches your installed APK by Package Name + SHA-1 (no client secret is stored in the APK).

## Step 5: Connect Inside SENA-BAR v2.0 (Manager Only)
1. Sign in as **Manager** -> open **Venue & Google Sheets Sync**.
2. Tap **Connect & Create Sheet** and sign in with the venue owner's Google Account.
3. **SENA-BAR v2.0** automatically creates the Google Drive backup folder (`SENA-BAR POS Backups/<Branch>`) and a multi-tab Google Sheet (and automatically upgrades existing v1.2 sheets by adding missing v2 tabs and refreshing headers):
   - **Core POS & Inventory Tabs:** `BranchSummary`, `Users`, `Products`, `Sales`, `SaleItems`, `StockMovements`, `PriceHistory`, `Expenses`, `AuditLogs`
   - **New v2.0 Tabs:**
     - `Rooms` — facility rooms inventory (room number, name, description, type, max occupants, nightly KES price, live status `AVAILABLE` / `OCCUPIED` / `MAINTENANCE`)
     - `RoomBookings` — guest check-ins, ID numbers, booking dates, nights, occupants, room total, accrued Bar & Kitchen folio charges, grand total, and checkout settlement details
     - `TabPayments` — settlement & tab payments for held bills, room folios, and open tabs
   - **Extended `Sales` v2.0 Columns (Z–AI):** `Order Type` (`COUNTER` / `HOLD_BILL` / `ROOM_TAB`), `Room #`, `Booking ID`, `Held At (EAT)`, `Hold Expires At (EAT)`, `Expired At (EAT)`, `Hold Approver`, `Settled At (EAT)`, `Settled By Manager`, and `Idempotency Key`.
4. **Zero-Duplicate Sync Architecture:** Sync runs through a process-wide mutex (`ExistingWorkPolicy.KEEP`), coalesces duplicate local queue entries, checks remote Column A IDs strictly before every append/upsert (never blind-appending on transient 429/5xx errors), and updates held/room orders in place via a single persistent `saleId` so items are never duplicated on settlement.
5. To connect a **2nd bar counter tablet, reception tablet, or kitchen KDS tablet** at the same venue, paste that Sheet's ID into **Existing Google Sheet ID -> Link**.
