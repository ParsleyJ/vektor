# iOS UI check

`ios-ui-check.sh '<destination>' <output directory>` runs the shared UI-test
scheme in Release and exports its result bundle, test results, metrics and
screenshots and hierarchy text attachments. Set `TEAM_ID` for device signing; output must be outside the
repository. The app's Xcode build phase invokes Gradle, so run this script
through the local Gradle build queue where one is required.
Set `ALLOW_PROVISIONING_UPDATES=1` with a nonempty `TEAM_ID` to permit automatic provisioning.

All 13 tests have passed on the simulator. On an iPad mini (6th generation, iPadOS 26.5) all 13 have
passed in an earlier version of the tests, which expected exactly 8 live slots and did not wait for
settled frames; the current version has not run there.
`test08SlotsPerformance` checks after each of two settled flick rounds that live slots stay
between 8 and 16, allowing for the visible board and a prepared board.
Screenshots require human visual judgment.
The drag motion draws circles as consecutive straight-drag chords, not one continuous touch.
