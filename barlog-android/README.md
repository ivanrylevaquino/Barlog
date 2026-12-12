# BarLog for Android

Native Android client for BarLog (Kotlin + Jetpack Compose). It talks to the same Spring Boot API as the
web app, so sessions, sets, videos and journal entries are shared between the two.

## What it does

- Sign in with email and password, or with Google (Credential Manager).
- Log a workout: exercise, progression, sets and reps (or seconds), added weight in kg or lb, RPE, notes.
- Film a set with the phone camera or pick a video. The clip uploads straight to object storage through a
  presigned URL; the pose service then counts reps, names the exercise and fills in the entry.
- Watch any set's video with its form feedback, edit or delete it, or run the analysis again.
- History with search, notes editing and delete; progress totals and charts; side-by-side compare;
  a post-workout journal; profile name, units and password.

## How a video travels

1. `POST /api/sets/{id}/video/upload-url` returns a 15-minute presigned PUT URL.
2. The app PUTs the file to storage directly (the API never handles the bytes).
3. `POST /api/sets/{id}/video/confirm` checks the object exists and queues the analysis.
4. The app polls `GET /api/sets/{id}` until the video is `COMPLETED` or `FAILED`.
5. Playback uses the short-lived presigned GET URL in `video.url`.

## Build

Requirements: JDK 17 or 21, Android SDK 35.

```bash
./gradlew testDebugUnitTest   # unit tests
./gradlew assembleDebug       # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease     # signed release APK, needs keystore.properties
```

`app/build.gradle.kts` sets `API_URL` and `GOOGLE_WEB_CLIENT_ID` as BuildConfig fields. Point `API_URL` at
`http://10.0.2.2:8080/api` to use a backend running on your machine from the emulator.

### Release signing

Create `keystore.properties` next to this file (it is git-ignored, as is `keystore/`):

```properties
storeFile=keystore/barlog-release.jks
storePassword=...
keyAlias=barlog
keyPassword=...
```

### Google sign-in

The app requests an ID token for the **web** OAuth client, so the backend verifies it like a web login.
Google only issues it if the Cloud project also has an **Android** OAuth client with package
`com.barlog.android` and the SHA-1 of the signing key:

```bash
keytool -list -v -keystore keystore/barlog-release.jks -alias barlog                      # release
keytool -list -v -keystore ~/.android/debug.keystore -alias androiddebugkey -storepass android  # debug
```

Each machine that builds debug APKs has its own debug key, so add one Android client per SHA-1.

## Layout

```
app/src/main/java/com/barlog/android/
  data/   API client, models, session store, video uploader, Google sign-in
  ui/     one package per screen, plus components/, theme/ and video/
```
