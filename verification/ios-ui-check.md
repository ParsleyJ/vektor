# iOS UI check

`ios-ui-check.sh '<destination>' <output directory>` runs the shared UI-test
scheme in Release and exports its result bundle, test results, metrics and
screenshots and hierarchy text attachments. Set `TEAM_ID` for device signing; output must be outside the
repository. The app's Xcode build phase invokes Gradle, so run this script
through the local Gradle build queue where one is required.
Set `ALLOW_PROVISIONING_UPDATES=1` with a nonempty `TEAM_ID` to permit automatic provisioning.

All 13 tests have passed on the simulator and on an iPad mini (6th generation, iPadOS 26.5), but two are
timing-sensitive. `test08SlotsPerformance` fails in about half of the simulator runs: after the flick back a
sliver of the second board stays on screen, so 16 slots are live instead of 8. `test05ClipCorners` can fail
before it opens its demo, when the catalog is still scrolling after a swipe and the settle check reads a row
that has just left the screen. Screenshots require human visual judgment.
The drag motion draws circles as consecutive straight-drag chords, not one continuous touch.
