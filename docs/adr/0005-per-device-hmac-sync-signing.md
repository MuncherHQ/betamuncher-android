# ADR-0005: Per-device HMAC signing instead of a shipped shared secret

**Status:** Accepted

## Context

Crowdsource uploads to `POST /api/sync` need authentication so the public dataset cannot be poisoned
by arbitrary clients. The obvious approach — ship a shared client secret in the APK — is worthless
in an open-source app: the secret is in the repository, and even in a closed app it is one
`strings` away. Rotating it would require a forced update of every install.

The app also has no user accounts. There is nothing to authenticate *as*, only a stable anonymous
device to attribute reports to.

## Decision

Each device mints its own signing key on first use and registers it with the backend.

- `SyncSigningKeyStore` generates 32 random bytes from `SecureRandom`, Base64-URL encodes them, and
  persists the value in encrypted storage under its own key alias
  ([ADR-0004](0004-encrypted-store-isolation-and-recovery.md)).
- Every chunk is signed `HMAC-SHA256("{timestamp}:{deviceId}:{body}")`, hex-encoded, sent as
  `X-Device-Id`, `X-Timestamp`, `X-Signature`. The timestamp is inside the signed message so it
  cannot be altered to extend a replay window.
- **The MAC is keyed with the *decoded raw bytes*, not the Base64 text.** The backend
  (`src/lib/hmac.ts` → `decodeDeviceSigningKey`) does the same; keying with the text would never
  verify. `decodeSecret` accepts both URL-safe and standard alphabets and tolerates missing
  padding, mirroring the backend's normalization.
- `signPayload` is a pure JVM function using `java.util.Base64` (available at minSdk 26) rather
  than `android.util.Base64`, so the signing contract is unit-testable without an Android runtime.
  A golden vector at `core/src/test/resources/sync-hmac-vector.json` is shared with the backend and
  pins the scheme on both sides.
- **Trust-on-first-use registration:** an unregistered device gets HTTP 401. The client retries
  that chunk exactly once with an `X-Device-Signing-Key` header so the server can register the key,
  then normal signing applies. There is no retry loop.
- Uploads are chunked at 500 records and are fire-and-forget: failures are logged and dropped.
  Only the HTTP status is logged, never the response body, because bodies are readable via logcat.

## Consequences

- The APK contains no signing secret, so extracting one is not a threat. Compromise is limited to
  one device's key.
- The scheme authenticates *continuity*, not identity. First contact is trust-on-first-use, so an
  attacker can still register keys; abuse control is the backend's problem (rate limiting,
  reputation), not the client's.
- Client and server share an unversioned wire contract — message layout, encoding, header names.
  Changing either side without the other silently breaks all uploads. The golden vector is the only
  thing that catches this, so it must be updated in lockstep across both repos.
- Losing the key (store corruption) simply re-registers the device; prior reports stay attributed
  to the old id.

## Enforced by

- [core/.../data/remote/BackendSyncService.kt](../../core/src/main/java/com/betamuncher/app/data/remote/BackendSyncService.kt)
- [core/.../data/remote/SyncSigningKeyStore.kt](../../core/src/main/java/com/betamuncher/app/data/remote/SyncSigningKeyStore.kt)
- `core/src/test/resources/sync-hmac-vector.json`, `BackendSyncServiceTest.kt`
- [SECURITY.md](../../SECURITY.md#crowdsource-sync-signing)
