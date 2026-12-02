package com.example.cathousemerge

import androidx.test.platform.app.InstrumentationRegistry

/**
 * Report screenshots (PNG files written to the device for docs and acceptance write-ups) are only
 * produced when the run asks for them:
 *
 *   ./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.screenshots=true
 *
 * They assert nothing, cost time on every capture and were a source of flaky redraw timeouts, so a
 * normal run skips them. Bitmaps that a test compares against are captured unconditionally.
 */
internal val reportScreenshotsEnabled: Boolean
    get() = InstrumentationRegistry.getArguments().getString("screenshots") == "true"
