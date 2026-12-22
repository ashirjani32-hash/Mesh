# MeshLink — Architecture, Database, Build & Two-Phone Testing Guide

## 1. Honest Offline & Long-Distance Communication Matrix

| Scenario | Transport Used | Needs Internet? | Needs SIM Balance / Plan? | Typical Range |
| --- | --- | --- | --- | --- |
| **Any distance, no Internet (Primary Offline)** | **Direct SIM SMS** (`SmsManager`, `SubscriptionManager`, `IncomingSmsReceiver`) | No | **Yes (carrier SMS plan/balance)** | Global cellular tower coverage |
| **Any distance, Messages App fallback** | **Native SMS Composer** (`ACTION_SENDTO` `smsto:`) | No | **Yes (carrier SMS plan/balance)** | Global cellular tower coverage |
| Any distance with Internet | **Cloud Firestore real-time sync** | Yes | Mobile data or Wi-Fi | Global |
| Nearby phones with zero SIM signal (Optional) | **Bluetooth Classic RFCOMM** / **Wi-Fi Direct TCP** | No | No | ~10m–100m direct |

> **Important engineering & policy notes:**
> - No Android app can send free, unlimited long-distance messages through SIM/cellular towers without either mobile data or an active carrier SMS plan. MeshLink never fakes delivery ticks or pretends SIM registration grants free tower messaging.
> - Direct `SEND_SMS` / `RECEIVE_SMS` works out of the box for direct APK installs on your own phones. If you later publish to Google Play, Play policy requires either qualifying as the user's **Default SMS Handler** or using the built-in `Messages App` (`ACTION_SENDTO`) fallback.

## 2. Database Structure

### Local Room Database (`meshlink_encrypted_cache.db`)
- `conversations` — direct, group, and local nearby P2P threads
- `messages` — full local chat history, offline `QUEUED` / `PENDING` messages, transport tags, replies, reactions, edit/delete flags, attachments
- `contacts` — cloud directory contacts, `READ_CONTACTS` imports, manual phone entries, blocklist flags
- `call_logs` — incoming, outgoing, missed, and `NO_NETWORK` call records
- `statuses` — 24-hour status updates
- `relay_packets` — encrypted store-and-forward envelopes awaiting relay (hop-bounded, unreadable by relaying device)

### Cloud Firestore Backend (Zero-Trust Rules in `/firestore.rules`)
- `/users/{userId}` — owner-only private PII (`email`, `phoneNumber`, privacy preferences)
- `/users/{userId}/blocked/{blockedUid}` — owner-only blocklist
- `/public_profiles/{userId}` — non-PII discovery card with ECDH P-256 `publicKey` and `safetyNumber`
- `/conversations/{conversationId}` — member-gated direct & group threads (`memberUids`)
- `/conversations/{conversationId}/messages/{messageId}` — denormalized `memberUids`, server timestamps, reaction/read/edit rules
- `/statuses/{statusId}` — explicit `viewerUids`-scoped 24-hour status updates
- `/calls/{callId}` — real-time call signaling (`RINGING` → `ACCEPTED` / `DECLINED` / `ENDED` / `MISSED`) with terminal state locking
- `/reports/{reportId}` — abuse reports readable only by the reporter

## 3. End-to-End Security
- **Android Keystore AES-256-GCM master key** wraps each device's **ECDH P-256 (`secp256r1`)** private identity key.
- Pairwise session keys derived via **ECDH + SHA-256 KDF** and used with **AES-256-GCM** (random 12-byte IV per message).
- Compact `ML1:<mode>:<iv>:<ciphertext>` envelope format works across Cloud, Bluetooth, Wi-Fi Direct, Mesh Relay, and optional encrypted SIM SMS fallback.
- Human-verifiable 24-digit SHA-256 **Safety Number** inside every chat and Settings.

## 4. Build & APK Generation Instructions
```bash
# Debug APK
./gradlew :app:assembleDebug

# Output path:
# app/build/outputs/apk/debug/app-debug.apk

# Release APK / AAB (configure signing keys securely)
./gradlew :app:assembleRelease
./gradlew :app:bundleRelease

# Run Firestore security rules tests against local emulator
FIRESTORE_EMULATOR_HOST="127.0.0.1:8085" node --test firestore.test.js
```

## 5. Testing Offline Messaging on Two Android Phones
1. Install `app-debug.apk` on both Phone A and Phone B.
2. Sign in once while online on both phones so Google identity & ECDH public keys sync.
3. **Long-distance offline via SIM SMS (Primary Mode — no Internet or Bluetooth needed):**
   - Open the **SIM SMS** tab on both phones and grant `SEND_SMS`, `RECEIVE_SMS`, and `READ_PHONE_STATE`.
   - Select your SIM slot (dual-SIM phones), enter Phone B's mobile number, type your message, and tap **Send via SIM**.
   - Phone A updates status (`PENDING` → `SENT` → `DELIVERED` or `FAILED`) strictly from real carrier `PendingIntent` callbacks.
   - Phone B automatically receives and stores the message in its local Room conversation via `IncomingSmsReceiver`.
4. **Optional short-range mode (only if both phones are within ~10–100m with zero SIM signal):**
   - Inside the **SIM SMS** tab, expand **Optional: Short-range Bluetooth / Wi-Fi Direct** to open Nearby Mesh Diagnostics and pair directly.
