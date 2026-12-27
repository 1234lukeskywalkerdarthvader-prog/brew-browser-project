# Brew for Android

Native Android app (Kotlin, no extra libraries). Needs Android 10 or newer.

## Get the APK, easiest way (no installs)

1. Make a free account at github.com and create a new repository (private is fine).
2. Upload everything in this folder to it. Make sure the hidden `.github/workflows/build-apk.yml` file gets there too.
   If it is missing: Add file > Create new file, type `.github/workflows/build-apk.yml` as the name, and paste the file's contents.
3. Open the repository's Actions tab. The "Build Brew APK" run starts by itself (or press Run workflow).
4. When it turns green (about 5 minutes), open the run and download `Brew-APK` at the bottom. Unzip it to get `app-debug.apk`.
5. Send the APK to your phone, open it, and allow "Install unknown apps" when asked.

## Or build it yourself

Install Android Studio, choose Open, pick this folder, wait for the sync to finish, then Build > Build APK(s).
The file ends up in `app/build/outputs/apk/debug/`.

## Update notices

Put the link to your update file in `app/src/main/java/com/brew/browser/Config.kt`. The file looks like this:

    { "latest": "1.1.0", "downloadUrl": "https://your-download-link" }

Raise `versionName` in `app/build.gradle.kts` and add an entry to `app/src/main/assets/patchnotes.json` for each release.
