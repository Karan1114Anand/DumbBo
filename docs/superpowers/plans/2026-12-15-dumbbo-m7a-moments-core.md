# M7a: Moments pure core + crypto Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:subagent-driven-development. Token-lean ruling (owner): sonnet implementers, ONE sonnet review of the whole M7a diff at the end. NEVER run git add/commit/push or change git state (owner is sole contributor; another session handles git). Never touch the phone. Never delete/modify anything outside the project. One foreground Gradle run at a time: `source scripts/env.sh && nice -n 10 ./gradlew testDebugUnitTest assembleDebug --console=plain --max-workers=4` (Bash timeout 600000).

**Goal:** the network-free core of Moments: friend code, end-to-end crypto, visibility rule, audiences, local friend store, image preparation.

**Architecture:** pure Kotlin in `com.dumbbo.domain.moments` (JVM-testable) plus one local DataStore store and one small Android image helper. Crypto uses platform primitives only (no new dependency): X25519 (`KeyAgreement "X25519"`) + HKDF-SHA256 (hand-rolled over `HmacSHA256`) + AES-256-GCM (`Cipher`). 
**Ruling:** the design spec says "Tink HPKE" but also leaves exact suite parameters to the builder; platform ECIES-style sealing (ephemeral X25519 → HKDF → AES-GCM) gives the same properties with zero new dependencies and runs in JVM unit tests (JDK 21 and Android 15 both provide X25519). Cost if wrong: swap `MomentCrypto` internals behind the same interface.

**Tech Stack:** Kotlin, JUnit4, DataStore Preferences (existing).

**Spec:** `docs/superpowers/specs/2026-12-15-dumbbo-m7-moments-design.md` (§3 rules, §5 crypto/friends, §6 visibility, §7b not in M7a).

## Global Constraints
- Server must never see plaintext photos: every photo byte array is encrypted before it leaves `MomentCrypto`; per-Moment random 256-bit content key; the content key is wrapped separately for each recipient (and for the sender).
- Friend cap **10**. Friend code = text, base32 (RFC 4648 alphabet, no padding, case-insensitive on decode) of: version byte `1`, user id (UTF-8 string up to 64 bytes, length-prefixed), 32-byte X25519 public key, nickname (UTF-8, sanitised, max 20 chars, length-prefixed), 4-byte CRC32 check; displayed in groups of 5 separated by `-`; decode ignores spaces, dashes, case.
- Visibility rule exactly as spec §6: visible if (unseen and age < 7 days) or (seen and age < 24 h and no newer Moment from that sender that this recipient has already received); display order: oldest unseen first, then the latest.
- Audiences: `ALL`, `CLOSE`, `CUSTOM` (spec §3.5); resolution happens on the phone and returns recipient friend ids only.
- Images: max 1280 px longest side, JPEG quality 80, EXIF orientation applied and ALL metadata dropped (re-encode from bitmap).
- Never throw on bad input from the network/user: decoders return null/`Result` failure; no secrets in logs or `toString()` of key classes.
- No new Gradle dependencies. No new permissions.

## Review Focus
1. Tampered/truncated ciphertext, wrong recipient key, empty photo, 5 MB photo → clean failure (null), never a crash and never plaintext.
2. Friend-code typos (case, spaces, one wrong character, truncated, wrong version, oversized fields, emoji nickname) → rejected by CRC/format, no exception.
3. Visibility boundaries: exactly 24 h, exactly 7 days, superseded-but-unseen, two Moments from one sender both unseen, clock skew (negative age), sender with 0 Moments.
4. Audience resolution when a friend is removed, the custom list holds unknown ids, CLOSE has no close friends (empty → caller must refuse to send), cap 10.
5. Nonce reuse: encrypting the same photo twice never produces the same ciphertext.

---

### Task 1: Friend code + identity types
**Files:** Create `domain/moments/Friend.kt`, `domain/moments/FriendCode.kt`; Test `domain/moments/FriendCodeTest.kt`.
**Interfaces — Produces:**
`data class Friend(val id: String, val nickname: String, val publicKey: ByteArray, val close: Boolean = false)` (override equals/hashCode on content; toString never prints the key);
`object FriendCode { fun encode(userId: String, publicKey: ByteArray, nickname: String): String; fun decode(text: String): Decoded?; data class Decoded(val userId: String, val publicKey: ByteArray, val nickname: String); const val MAX_NICKNAME = 20; fun sanitizeNickname(raw: String): String }` (sanitize: trim, drop control/format chars, collapse whitespace, cap 20 code points, never split surrogates; decode returns null if the sanitised nickname is empty).
- [ ] Tests first: round trip; lower-case/space/dash tolerant; each of Review Focus 2; same input → same code; code groups of 5 with `-`.
- [ ] Implement; run tests.

### Task 2: MomentCrypto
**Files:** Create `domain/moments/MomentCrypto.kt`; Test `MomentCryptoTest.kt`.
**Interfaces — Produces:**
`class KeyPair32(val publicKey: ByteArray, val privateKey: ByteArray)` (toString redacted);
`object MomentCrypto { fun newKeyPair(): KeyPair32; fun newContentKey(): ByteArray /*32 bytes*/; fun encrypt(plain: ByteArray, contentKey: ByteArray): ByteArray /*12-byte random nonce || GCM ciphertext+tag*/; fun decrypt(blob: ByteArray, contentKey: ByteArray): ByteArray?; fun wrapKey(contentKey: ByteArray, recipientPublic: ByteArray): ByteArray /*ephemeral pub(32) || nonce(12) || AES-GCM(HKDF(shared, info="dumbbo-moment-v1"))*/; fun unwrapKey(wrapped: ByteArray, recipient: KeyPair32): ByteArray? }`.
- [ ] Tests first: encrypt/decrypt round trip (0 bytes, 1 byte, 5 MB); two encryptions of the same data differ; tamper one byte → null; truncated → null; wrong key → null; wrap/unwrap for 3 recipients, each can open, a 4th cannot; wrapped blob for the same key/recipient differs each time; invalid public key length → throws IllegalArgumentException from wrap only (callers validate friends), unwrap of garbage → null. Use a deterministic X25519 known-answer check only if the JDK exposes it; otherwise skip.
- [ ] Implement with `KeyAgreement.getInstance("X25519")`, `KeyPairGenerator "X25519"`, raw 32-byte key extraction/import via `XECPublicKeySpec`/`XECPrivateKeySpec` (little-endian u-coordinate), HKDF-SHA256 extract+expand over `Mac HmacSHA256`, `Cipher AES/GCM/NoPadding` with 128-bit tag, `SecureRandom` for nonces. Verify the key encode/decode helpers on both JDK 21 and (by reading docs, no device) Android's Conscrypt API surface used.

### Task 3: Visibility, audiences
**Files:** Create `domain/moments/MomentVisibility.kt`, `domain/moments/Audience.kt`; Tests `MomentVisibilityTest.kt`, `AudienceTest.kt`.
**Interfaces — Produces:**
`data class InboxMoment(val id: String, val senderId: String, val createdAtMillis: Long, val seenAtMillis: Long?, val receivedAtMillis: Long)` (receivedAt = when this phone first fetched it; used for the "already received" supersede check);
`object MomentVisibility { const val SEEN_TTL_MILLIS = 24h; const val UNSEEN_TTL_MILLIS = 7d; fun visible(all: List<InboxMoment>, nowMillis: Long): List<InboxMoment> /*per spec §6 grouped per sender, ordered: unseen oldest-first, then seen, newest last across senders by createdAt*/; fun expiredIds(all: List<InboxMoment>, nowMillis: Long): List<String> /*Moments to purge locally*/ }`.
`enum class AudienceKind { ALL, CLOSE, CUSTOM }`; `object Audience { const val MAX_FRIENDS = 10; fun resolve(kind: AudienceKind, friends: List<Friend>, customIds: Set<String>): List<String> /*friend ids; unknown custom ids dropped; order = friends order; empty list possible*/; fun canAdd(current: Int): Boolean }`.
- [ ] Tests first for every Review Focus 3 and 4 case, plus an unseen Moment superseded by a newer unseen one (both stay visible, old first).
- [ ] Implement; negative age (clock skew) is treated as age 0.

### Task 4: FriendStore (local)
**Files:** Create `domain/moments/FriendCodec.kt`, `data/FriendRepository.kt`; wire `friendStore` lazily in `app/DumbBoApp.kt` with its OWN DataStore file `"friends"` and an `emptyPreferences()` corruption handler (copy how `moodStore`/`habitStore` are declared); Test `FriendCodecTest.kt`, `FriendStoreTest.kt` (fake DataStore like `MoodStoreTest`).
**Interfaces — Produces:** `FriendCodec.encode(List<Friend>, customIds: Set<String>, myNickname...)` is NOT needed; keep it to `encode(friends: List<Friend>, customIds: Set<String>): String` / `decode(text): Pair<List<Friend>, Set<String>>` (v1 header, percent-escaped fields, key as hex, corrupt lines skipped, cap 10, duplicate ids keep first);
`interface FriendStore { val friends: Flow<List<Friend>>; val customIds: Flow<Set<String>>; suspend fun add(f: Friend): Boolean /*false if cap, duplicate id, or write error*/; suspend fun remove(id: String): Boolean; suspend fun setClose(id: String, close: Boolean): Boolean; suspend fun setCustom(ids: Set<String>): Boolean }`; `class DataStoreFriendStore(store: DataStore<Preferences>) : FriendStore` (atomic edit, IOException → false/empty, rethrow CancellationException; removing a friend also removes it from customIds).
- [ ] Tests first: codec round trip with hostile nicknames (`|`, `%`, newline, emoji), corrupt line skipped, cap, duplicate; store add/remove/cap/setClose/setCustom, remove clears custom membership.
- [ ] Implement.

### Task 5: ImagePrep
**Files:** Create `domain/moments/ImageSize.kt` (pure), `data/ImagePrep.kt` (Android); Test `domain/moments/ImageSizeTest.kt`.
**Interfaces — Produces:** `object ImageSize { const val MAX_SIDE = 1280; fun fit(width: Int, height: Int, maxSide: Int = MAX_SIDE): Pair<Int, Int> /*keeps aspect, never upscales, min 1*/ }`; `object ImagePrep { fun prepare(source: ByteArray): ByteArray? }` — decodes with `inSampleSize` first (avoid OOM), applies EXIF orientation via `ExifInterface` reading from the source bytes, scales to `ImageSize.fit`, compresses JPEG q80 from the bitmap (this drops all EXIF/GPS), recycles bitmaps, returns null on undecodable input or OOM (catch `OutOfMemoryError`).
- [ ] Tests first for `ImageSize.fit` (landscape, portrait, square, smaller than max, 1×1, huge, zero/negative → (1,1)). `ImagePrep` is Android-only: compile-checked, not unit-tested (note this in the report).
- [ ] Implement; add `androidx.exifinterface:exifinterface` ONLY if `android.media.ExifInterface` (platform) cannot read from a stream on minSdk 35 — it can, so use the platform class and add no dependency.

### Task 6: Verify
- [ ] Full `./gradlew testDebugUnitTest assembleDebug` passes (existing 575 tests + new). Write the report `.superpowers/sdd/2026-12-15-dumbbo-m7a-moments-core/task-N-report.md` per task (short). Confirm merged manifest still lacks INTERNET/CAMERA (M7a adds none).
