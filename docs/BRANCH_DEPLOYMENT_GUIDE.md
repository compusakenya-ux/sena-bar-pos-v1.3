# SENA-BAR v2.0 — Bar, Restaurant & Rooms USB ADB Deployment Guide

You can install **one single universal APK** (`com.senabar.pos`, `versionName = "2.0"`, `versionCode = 3`) onto Android phones or tablets for any bar, lounge, pub, nyama choma joint, sports bar, guesthouse, or hotel restaurant across Kenya. Upgrading over v1.2 preserves all local data automatically via Room `MIGRATION_1_2`.

## 1. Preparing the Bar / Restaurant Android Phone or Tablet
1. Open **Settings -> About Phone** and tap **Build Number** 7 times until *"You are now a developer!"* appears.
2. Open **Settings -> System -> Developer Options** and turn ON **USB Debugging**.
   - **Xiaomi / Redmi / Poco**: Also enable **Install via USB** and **USB Debugging (Security Settings)**.
   - **Tecno / Infinix / Itel**: Enable **USB Debugging** and accept the RSA fingerprint prompt when plugged into your laptop.
3. Connect the device to your Windows PC via USB data cable and tap **Always allow from this computer -> Allow**.

## 2. Install via USB ADB (One Click)
Run from the project folder in PowerShell (or double-click `scripts\install-via-adb.bat`):
```powershell
.\scripts\install-via-adb.ps1
```
To install a pre-built APK directly onto another counter phone, reception tablet, waiter tablet, or kitchen display tablet without rebuilding:
```powershell
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

## 3. On-Site Branch Provisioning (Per Venue)
When **SENA-BAR v2.0** launches for the first time on a new venue's device:
1. Enter the venue's **Business Name**, **Business Type** (`Bar & Grill`, `Lounge & Club`, `Sports Bar`, `Pub & Restaurant`, or `Hotel Bar`), **Branch Name**, **Location**, **Phone**, and optional **KRA PIN / M-Pesa Till / Paybill**.
2. Create the initial **Manager** account (Name + 4-6 digit PIN), and optionally set starter PINs for **Supervisor**, **Waiter**, and **Chef / Kitchen**.
3. Choose whether to load the **Kenyan Bar & Restaurant Starter Menu** (Kenyan beer brands, spirits/tots, wines/cocktails, soft drinks, nyama choma, fish & mains, and sides in KES) or start with a blank menu. Ten default facility rooms (`101–401`) are automatically seeded in the independent **Rooms** tab and editable by Manager/Supervisor.
4. Go to **Staff & 4-Role Access** to configure staff across all **4 Hospitality Roles**:
   - **Manager (`MANAGER`)**: Full business control — venue setup, user management, cost/margin & full financial reports, stock/menu pricing, voids/discounts, rooms management, POS, read-only KDS, audit trail, Google Drive/Sheets sync & CSV backup, and **exclusive authority to unlock & settle expired UNPAID (>3h) held bills**.
   - **Supervisor (`SUPERVISOR`)**: Floor & shift supervision — POS sales, table/tab management, rooms booking & management, **Supervisor PIN approval for opening & adding items to HOLD bills (<= 3h)**, read-only KDS monitoring, void/refund approval & PIN override, shift discounts, stock receiving/edits, shift sales reports, and audit trail view. *(Cannot settle expired UNPAID >3h bills.)*
   - **Waiter (`WAITER`)**: Front-of-house service — POS order taking (`Pay Now`, `HOLD <= 3h` with Supervisor PIN, or `Charge to Room` for active guests), room bookings, table/tab open & settle, send bar/kitchen tickets, print/share receipts, view own shift sales; voids/discounts/holds require **Supervisor/Manager PIN approval**.
   - **Chef / Kitchen (`CHEF_KITCHEN`)**: Kitchen Display System (KDS) exclusive — view incoming food/grill tickets (including Bar/Kitchen orders on Held bills and Room folios), progress `PENDING -> PREPARING -> READY -> SERVED`, and 86 (mark out-of-stock) kitchen dishes in real time.
5. Go to **Venue & Google Sheets Sync** to connect the owner's Google Account and auto-create their Branch Google Sheet (or run 100% offline with **Export Full Offline CSV Backup**).

## 4. Key v2.0 Features, Security & Offline Reliability
- **Independent Rooms Tab (`Rooms`)**: Dedicated guest booking form (Names, ID Number, pre-populated Room Number dropdown with Available/Occupied counts & descriptions, Calendar DatePickers, Occupants stepper, Price/Night & live Total), Active Guests folio management, Bar & Kitchen order accrual onto occupied rooms, and unified Room Check-Out settlement.
- **HOLD & Staged Payments (`<= 3 Hours`)**: Customers can choose **Pay Now** or **HOLD** without blocking subsequent customer orders/receipts. Every HOLD creation and every subsequent item batch requires a **Supervisor Approval PIN**. After 3 hours, unpaid holds automatically turn `UNPAID`, lock against further additions, and require **Manager credentials ONLY** to settle.
- **Zero-Duplicate Google Sheets Sync**: Process-wide mutex, `ExistingWorkPolicy.KEEP`, strict Column-A remote ID deduplication, checkout idempotency keys, and UI double-tap guards prevent duplicate sales or line items under retries or concurrent syncs.
- **Receipt Footer**: Every printed, thermal, Kitchen Order Ticket (KOT), and WhatsApp/shared receipt displays `Poughkeepsie Limited-All Rights Reserved`.
- **Zero Firebase dependency**: All data is stored locally in an offline-first Room SQLite database (`SenaBarDatabase`), with optional direct Google Drive & Google Sheets sync.
- **No unencrypted cloud auto-backup**: `backup_rules.xml` and `data_extraction_rules.xml` exclude local SQLite databases and PIN hashes from Android Auto Backup; cleartext HTTP traffic is disabled.
- **Immutable Ledger & SHA-256 Audit Chain**: Completed sales, held bills, expirations, voids/reversals, PIN overrides, room bookings/checkouts, kitchen 86/status updates, stock/price edits, user role changes, and login attempts are recorded in a tamper-evident hash chain.
