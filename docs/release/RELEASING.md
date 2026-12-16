# Releasing

Maintainer notes for cutting a release. Contributors do not need any of this; every check a pull
request must pass is in [CONTRIBUTING.md](../../CONTRIBUTING.md).

Use the **`play`** flavor for Google Play and the **`fdroid`** flavor for F-Droid and sideloading.
Both ship every feature ([ADR-0012](../adr/0012-retire-the-paywall.md)).

## 1. Bump the version

In `app/build.gradle.kts`:

- `versionName` follows semantic versioning (`0.1.0`).
- `versionCode` must increase on **every** Play upload. The scheme is
  `major*10000 + minor*100 + patch`, so `0.1.0` is `100` and `1.2.3` is `10203`.

Add a matching changelog under `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`.
F-Droid shows it as the release notes; paste the same text into Play Console.

## 2. Signing

### Release keystore (once)

```powershell
keytool -genkey -v -keystore betamuncher-release.jks -keyalg RSA -keysize 2048 -validity 10000 -alias betamuncher
```

Keep the keystore and its passwords outside the repository and backed up; losing them means
losing the ability to update the Play listing (unless Play App Signing holds the app key). The
`*.jks`, `*.keystore` and `local.properties` patterns are gitignored.

### Local builds

Copy [`local.properties.example`](../../local.properties.example) to `local.properties` and fill
in `RELEASE_STORE_FILE`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS` and `RELEASE_KEY_PASSWORD`.
Without them, `bundlePlayRelease` and `assemblePlayRelease` stop at the signing guard in
`app/build.gradle.kts` instead of producing an unsigned upload artifact. `assembleFdroidRelease`
still builds, unsigned.

### CI

`build.yml` signs a Play bundle only when the `RELEASE_KEYSTORE_BASE64` repository secret is set
(with `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS` and `RELEASE_KEY_PASSWORD`). Without it the step
is skipped with a notice. Pull requests from forks never receive repository secrets, so they
always skip it.

## 3. Google Play (`play` flavor)

```powershell
.\gradlew.bat bundlePlayRelease
```

Upload `app/build/outputs/bundle/playRelease/app-play-release.aab` in Play Console under
**Release**, on the internal, closed or production track.

- **Listing text and graphics** live in `fastlane/metadata/android/en-US/`. Paste the title,
  descriptions and changelog into the Console and upload the icon, feature graphic and
  screenshots from there, so the Play and F-Droid listings stay identical.
- **Tip jar (optional).** Under **Monetize → In-app products**, create one-time **consumable**
  products matching `DONATION_PRODUCT_IDS` (default `donate_small,donate_medium,donate_large`;
  override in `local.properties`). A tip unlocks nothing. If the products do not exist, the
  support section is omitted, header included, and the build is unaffected.
- **Play Integrity (optional).** Under **Test and release → App integrity**, link a Google Cloud
  project to the Play Integrity API and set its project number as
  `PLAY_INTEGRITY_CLOUD_PROJECT_NUMBER` in `local.properties`. Crowdsource uploads then carry an
  attestation about once a day; without it they go out unattested, as before. The server side and
  the rollout order are in `betamuncher-web/docs/play-integrity.md`. **Before the first build with
  a project number ships**, update the crowdsourcing consent text (first-run setup page and Settings),
  the web privacy policy and the Data safety form: each attested upload sends Google Play a
  SHA-256 digest of that upload, and the current wording names only betamuncher.com.
- **Declarations.** Keep the `QUERY_ALL_PACKAGES` declaration and the Data safety form aligned with
  [SECURITY.md](../../SECURITY.md#query_all_packages): the app scans installed packages locally and
  uploads only apps with a beta, and only with crowdsourcing consent.

## 4. F-Droid (`fdroid` flavor)

F-Droid builds and signs the APK from source, from a tag.

- Listing text, icon and screenshots are read from `fastlane/metadata/android/` automatically.
- The draft build recipe for [fdroiddata](https://gitlab.com/fdroid/fdroiddata) is
  [`fdroid/com.betamuncher.app.yml`](fdroid/com.betamuncher.app.yml). Its header lists the steps to
  run before submitting a merge request.
- External funding links ship on this flavor only
  ([ADR-0014](../adr/0014-funding-links-are-fdroid-only.md)). Fill in the handles in
  `app/src/fdroid/java/com/betamuncher/app/donation/DonationLinks.kt`, or leave the placeholders and
  the support section stays hidden.

## 5. Tag and publish the GitHub release

```bash
git tag -s v0.1.0 -m "v0.1.0"
git push origin v0.1.0
```

Pushing a `v*` tag runs `release.yml`. It runs lint, both flavors' unit tests, static analysis and
the F-Droid flavor guard itself, rather than trusting that `build.yml` vetted the tagged commit, then
builds the F-Droid release APK and creates a GitHub Release with generated notes. That CI APK is
**unsigned** and meant for verification, not for installing.

## Store screenshots

The six phone screenshots are reproducible from a debug build's demo mode; see
[`scripts/store-screenshots/`](../../scripts/store-screenshots/README.md).

## Troubleshooting

| Issue | Fix |
| --- | --- |
| Play release build stops at the signing guard | Set the `RELEASE_*` keys in `local.properties` |
| Tip jar section missing | Create consumable products matching `DONATION_PRODUCT_IDS` in Play Console; test with a licensed tester account |
| Donation links missing | F-Droid: fill in `DonationLinks.kt`. Play: expected, the Play build ships no external links ([ADR-0014](../adr/0014-funding-links-are-fdroid-only.md)) |
| `verifyFdroidFlavorIsClean` fails | A dependency reached the F-Droid classpath. Move it to `playImplementation` or exclude the transitive pull |
