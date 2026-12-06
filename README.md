# passage-android

**agepass** is a small Android password manager for [passage](https://github.com/FiloSottile/passage) stores. It works like Android Password Store, but it supports only **post-quantum age keys**: hybrid ML-KEM-768 + X25519 recipients (`age1pq1…`) and their identities (`AGE-SECRET-KEY-PQ-1…`).

The app has no crypto code of its own. Every encryption, decryption and key generation runs through the official Go [`age`](https://github.com/FiloSottile/age) binaries (v1.4.0), built from source and bundled in the APK.

## Features

- **Keys:** generate a post-quantum key on the device or import one. The key is stored encrypted with an Android Keystore key, and unlocking needs a fingerprint or the device PIN when a screen lock is set. You can export the key and show your public key as a QR code.
- **Store:** passage layout, with one `*.age` file per entry. Each entry is encrypted to the nearest `.age-recipients` file, so sub-folders can have their own recipients. Classic (non-PQ) recipients are refused.
- **Entries:** browse folders, search, view, add, edit, move/rename and delete. Moving an entry to a folder with different recipients re-encrypts it.
- **Entry format (pass/passage):** the first line is the password. `key: value` lines are fields, `user` / `username` / `login` / `email` gives the username, and `otpauth://totp/…` adds a live TOTP code.
- **Password generator:** length and symbol options.
- **Clipboard:** copies are marked sensitive and cleared after a delay you can set.
- **Git:** clone over HTTPS (username + token) or SSH (generated Ed25519 key, host key trusted on first use). Every change is committed, and sync runs pull --rebase then push, automatically or by hand.
- **Storage:** keep the store in app-private storage, or open an existing folder on the device (for example one kept in sync by Syncthing).
- **Recipients:** add your key to `.age-recipients`, and re-encrypt the whole store.
- **Autofill service:** suggests entries that match the app or website, after you unlock.
- **Lock:** the app locks after some minutes in the background, and screenshots are blocked.

## Install with Obtainium

1. In [Obtainium](https://github.com/ImranR98/Obtainium), choose **Add app**.
2. Paste `https://github.com/polyedre/passage-android` and add it.
3. Obtainium installs the APK from the latest GitHub release and tracks new versions.

All releases are signed with the same key, so updates install over the previous version.

## Getting started

1. Open the app and choose **Create a new key**, or import an existing `AGE-SECRET-KEY-PQ-1…` key.
2. Set up the store in one of three ways: clone a git repository, use a folder on the device, or create a new store.
3. If you cloned someone else's store, ask an existing member to add your public key (`age1pq1…`, shown in Settings) to `.age-recipients` and re-encrypt.

To create a compatible key on a computer:

```sh
age-keygen -o key.txt         # post-quantum by default since age 1.4
passage init "$(age-keygen -y key.txt)"
```

## Building

You need JDK 17, Go (version from `native/go.mod`) and the Android SDK (platform 35). The build compiles `age` and `age-keygen` for each ABI from `native/go.mod`, pinned by `native/go.sum`.

```sh
./gradlew :app:assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:testDebugUnitTest    # round-trip tests against host age binaries
```

To make a signed release build, create `keystore.properties` with `storeFile`, `storePassword`, `keyAlias` and `keyPassword`, then run:

```sh
./gradlew :app:assembleRelease -PappVersion=1.2.3
```

### Releases

Pushing a `vX.Y.Z` tag starts `.github/workflows/release.yml`. The workflow builds, tests, signs and publishes the APK. It needs these repository secrets:

- `KEYSTORE_BASE64`
- `KEYSTORE_PASSWORD`
- `KEY_ALIAS`
- `KEY_PASSWORD`

## Preview on a laptop (Linux, KVM)

The `dev/` scripts run the app in an emulator with limited CPU use:

```sh
nix-build dev/emulator.nix -o .emulator-sdk   # emulator + system image, once
dev/emulator &                                # pinned to 2 CPUs, low priority
dev/gradle :app:assembleDebug
.emulator-sdk/libexec/android-sdk/platform-tools/adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## License

MIT, see [LICENSE](LICENSE). The bundled components and their licenses are listed in [THIRD_PARTY.md](THIRD_PARTY.md).
