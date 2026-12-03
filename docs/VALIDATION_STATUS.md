# Ping 1.2.0 validation status

## Passed in this preparation environment

- Combined project package was assembled from the uploaded Ping source and the REA reliability patch.
- `python scripts/verify_project.py`: **80/80 static checks passed**.
- The Android manifest parses as XML; required deep-link scheme and launcher declaration are present.
- The supplied Ping logo remains a valid 1254 × 1254 PNG and is retained unchanged.
- The Android build workflow uses `android-actions/setup-android@v4`, verifies the project, runs `testDebugUnitTest assembleDebug`, and uploads the debug APK.
- The auth callback pure-JVM parser smoke checks were run during patch preparation; dedicated JUnit regression tests are included in the project.
- The REA analysis workflow is included as a separate, read-only static-analysis lane.

## Not passed / still requires GitHub Actions or real devices

- This container has no Gradle installation or Android SDK/ADB. The exact 1.2.0 merged UI source has not been compiled into an APK here.
- The exact 1.2.0 Android unit-test suite has not been run here. GitHub Actions must report success after this snapshot is applied.
- No live Supabase two-account/two-device messaging, image upload, read marker, block isolation or reconnect test was run here.
- No on-device performance, battery, contrast, TalkBack, font-scaling, tablet or landscape review was run here.
- No independent security assessment, penetration test, or end-to-end encryption review has been completed.

A prior green build of an earlier revision does not establish that this revised 1.2.0 source compiles. Run the included GitHub Actions workflow on this exact snapshot before installing it or treating it as a release candidate.
