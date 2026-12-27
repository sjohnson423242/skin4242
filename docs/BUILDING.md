# Building, signing and releasing

## Build

GitHub Actions builds and tests every push (`.github/workflows/build.yml`):

1. `tests/page` runs the page script in Chrome against a made-up copy of Instagram's layout.
2. Gradle builds the app, runs the unit tests and treats every lint warning as an error.
3. The app is tested on Android 16 and 17 emulators, also against the made-up site. The release build
   is then opened once, offline, to check that it starts. Google's Android 17 emulator can crash by
   itself before the app is opened. The build then goes on with a warning, so look for "NOT TESTED" in
   the `builds` branch's README.
4. The results and screenshots go to the `builds` branch, which is overwritten each time. The unsigned
   APK is included only if no test failed and Android 16 was tested.

To do the same on a computer with the Android SDK:

```sh
./gradlew :app:assembleRelease :app:testDebugUnitTest :app:lintRelease
(cd tests/page && npm ci && npm test)
```

The debug build is for tests only. It never contacts Instagram.

## Sign

The APK from GitHub is unsigned. It is signed separately, so GitHub never holds the key. First check in
the `builds` branch's README that it was built from the commit you mean to release.

```sh
sha256sum --check SHA256SUMS
zipalign -p 4 app-release-unsigned.apk following.apk
apksigner sign --ks following.jks following.apk
apksigner verify --print-certs following.apk
```

**Keep the key.** Android accepts an update only from the same key. Without it, the app must be removed
and installed again, which signs you out. Never commit it: this repository is public.

## Release

Raise `versionCode` and `versionName` in `app/build.gradle.kts` first. Android refuses to install a
lower `versionCode` over a higher one.

## Add or update a library

Downloads are checked against `gradle/verification-metadata.xml`. After changing a version, run this
and read the difference before committing it:

```sh
./gradlew --write-verification-metadata sha256 :app:assembleRelease :app:assembleDebug \
  :app:assembleDebugAndroidTest :app:testDebugUnitTest :app:lintRelease
```

## When Instagram changes its layout

Everything that depends on the layout is in `app/src/main/assets/skin/skin.js`, and the addresses are
in `Urls.java`. Ask for the **Layout report** first (More > Layout report). Copy the new layout into
`app/src/debug/assets/fixtures/site.html`, see the test fail, and then fix the script.
