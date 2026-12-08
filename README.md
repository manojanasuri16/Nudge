# Nudge

Offline Android reminders for tasks, habits, medicine, supplements and workouts. No account, no ads, no internet permission.

<p>
<img src="appdrop/screenshots/01-today.png" width="220">
<img src="appdrop/screenshots/02-history.png" width="220">
<img src="appdrop/screenshots/03-reminders.png" width="220">
</p>

[Download from AppDrop](https://appdrop-store.vercel.app/apps/nudge) (Android 8.0+)

## Build

    ANDROID_HOME=~/android-sdk ./gradlew testDebugUnitTest assembleDebug

Release signing reads `NUDGE_STORE_FILE`, `NUDGE_STORE_PASSWORD`, `NUDGE_KEY_ALIAS` and `NUDGE_KEY_PASSWORD` from `~/.gradle/gradle.properties`.

Schedule logic is in `Model.kt` (pure Kotlin, tested). One exact alarm is set at a time (`Alarms.kt`).

## License

MIT. The Bricolage Grotesque font is under the OFL (`third_party/BricolageGrotesque-OFL.txt`).
