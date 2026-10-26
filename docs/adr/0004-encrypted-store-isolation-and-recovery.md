# ADR-0004: Per-secret keystore aliases with recover-once, fail-closed access

**Status:** Accepted

> **Amended 2026-10-26:** Write outcomes are now reported. `CookieStore.saveCookies` returns
> whether the session persisted, and login completes only on a confirmed write. The decision is
> unchanged.

## Context

Three independent secrets live on the device: the Google Play session cookies, the anonymous
device id, and the crowdsource HMAC signing key. All three use `EncryptedSharedPreferences`.

`EncryptedSharedPreferences` decrypts **lazily**. A master key that has been wiped or invalidated —
OEM backup/restore onto new hardware, an OS upgrade, `KeyPermanentlyInvalidatedException` — does
not fail at construction. It fails on an ordinary `getString` or `commit`, arbitrarily later.
Guarding only the constructor therefore converts a one-time construction crash into a crash on
every subsequent access, typically inside the background sync worker.

A naive recovery ("delete everything and start over") is also wrong: a corrupt cookie store would
destroy the device id, re-registering the device with the crowdsource backend and orphaning its
prior contributions.

## Decision

Route **every** read and write through `RecoverableEncryptedPrefs.access()`, and give each store
its own keystore alias and prefs file.

- One recovery attempt, never recursive: on any storage exception, delete this store's prefs file
  and *only its own* key alias, rebuild the handle once, retry the operation. A second failure
  returns the caller's fallback value.
- **Fail closed, never fall back to plaintext.** If the encrypted handle cannot be rebuilt, callers
  get `null`/`false`. Losing a secret is acceptable; writing it unencrypted is not.
- Dedicated aliases — `betamuncher_cookies`, `betamuncher_device`, `betamuncher_sync` — so blast
  radius is exactly one secret.
- `CancellationException` is rethrown rather than swallowed, so coroutine cancellation is not
  mistaken for storage corruption.
- Writes use `commit()`, not `apply()`. Callers already suspend on `Dispatchers.IO`, and the next
  step (auth check, navigation) depends on durability — a fire-and-forget write would let
  navigation outrun persistence.
- **The write outcome is returned, not dropped.** `CookieStore.saveCookies` and
  `SessionRepository.saveSession` report whether the session reached disk — `false` when the handle
  cannot be rebuilt, or when `commit()` itself returns `false` without throwing. Failing closed is
  only safe if the caller can tell: login completes only on `true`, and otherwise stops on a
  save-failure screen that offers a retry.
- The legacy plaintext device id is migrated lazily on first read, not in `init`, so constructing a
  store never blocks the injecting thread on a disk decrypt. The legacy file is cleared only after
  the encrypted write is confirmed.

## Consequences

- Keystore corruption degrades to a re-login (cookies) or a new anonymous identity (device id,
  signing key) instead of a crash loop.
- Recovery is silent and destructive by design; there is no user-visible signal that a secret was
  discarded, and no telemetry counts it.
- A session write that fails even after recovery is *not* silent. Before its outcome was reported,
  login declared success, Home found no session and sent the user back to sign in — a loop with
  nothing on screen to say why.
- Every accessor must return a sensible fallback. A caller that treats `null` cookies as "logged
  in" would reintroduce the crash this design removes.
- Three keystore aliases must stay distinct. Reusing an alias across stores silently restores the
  shared-blast-radius failure mode.

## Enforced by

- [core/.../data/remote/CookieStore.kt](../../core/src/main/java/com/betamuncher/app/data/remote/CookieStore.kt) — `RecoverableEncryptedPrefs`
- [core/.../data/remote/DeviceIdStore.kt](../../core/src/main/java/com/betamuncher/app/data/remote/DeviceIdStore.kt)
- [core/.../data/remote/SyncSigningKeyStore.kt](../../core/src/main/java/com/betamuncher/app/data/remote/SyncSigningKeyStore.kt)
- [core/.../ui/screen/login/LoginViewModel.kt](../../core/src/main/java/com/betamuncher/app/ui/screen/login/LoginViewModel.kt) — completes login only on a confirmed write
- `core/src/test/.../EncryptedStoreRecoveryTest.kt` — injects a failing `EncryptedPrefsFactory`,
  including a commit rejected without an exception
- `core/src/test/.../LoginViewModelTest.kt`
