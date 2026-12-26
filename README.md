# Reel Saver

Share a public Reddit video or an Instagram photo, carousel, or reel to **Reel Saver**.
Photos are numbered in slide order in **Download/Reel Saver/&lt;post-code&gt;/**.
Videos are saved to **Movies/Reel Saver** in the gallery.

- No Instagram login. Reel Saver never asks for your password or cookies.
- Because of that, posts from private accounts can't be saved. The app says so plainly
  when that happens.
- You can also open the app and paste a post or reel link yourself.

## Install

Download the APK from the [latest release](../../releases/latest) on your phone and open it.
Android will ask you to allow installs from your browser or file manager the first time.

Every release is signed with the same key, so a new version installs over the old one.

## Use it

**From the Reddit website:** open a public Reddit-hosted video in your browser, tap
**Share**, and choose **Reel Saver**. Leave the post open while it loads in the app.
If Reddit asks you to verify that you are human, complete the check and tap **Check post**.
You can cancel at any time while the page is open. Login-only posts and videos
hosted on other sites are unsupported.

**From Instagram:** open a post or reel, tap the share (paper plane) button, tap **Share** if
Instagram shows its own share screen first, and pick **Reel Saver**. You'll get a
notification when the download is complete.

**From the app:** open Reel Saver, paste a post or reel link, and tap **Download**.

## How it works

Reddit post links open in a signed-out WebView. Its cookies are cleared when you
leave the page. Direct v.redd.it links skip this step. Reel Saver reads the DASH
playlist, selects the highest resolution MP4 video and highest bitrate MP4 audio
when available, and combines the tracks on the phone without re-encoding.
Temporary tracks use app cache space during the download.

Instagram serves link-preview crawlers a public page for each public reel that contains
the direct video file. Reel Saver asks for that page (the embed page first, then the
normal one), pulls out the MP4 link, and downloads it into `Movies/Reel Saver` using
Android's MediaStore, so no storage permission is needed. If Instagram changes those
pages, this can break; the app tries a few page variants before giving up.

## Build

Needs JDK 17 or newer and the Android SDK (platform 36).

```
./gradlew assembleRelease
```

Release signing is read from the environment (`REELSAVER_KEYSTORE_FILE`,
`REELSAVER_KEYSTORE_PASSWORD`, `REELSAVER_KEY_ALIAS`, `REELSAVER_KEY_PASSWORD`) or from an
untracked `keystore.properties` in the project root (`storeFile`, `storePassword`,
`keyAlias`, `keyPassword`). Without either, the release APK is left unsigned.

## Release

Push a tag like `v1.0.0` matching `appVersion` in `app/build.gradle.kts`, with a matching
section in `CHANGELOG.md`. GitHub Actions builds the signed APK and publishes the release.
