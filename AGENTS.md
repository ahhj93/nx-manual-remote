# AGENTS.md

Instructions for AI coding agents working in this repository. Human contributors should start with [CONTRIBUTING.md](CONTRIBUTING.md); its rules apply to agents too.

## What this project is

NX Manual Remote adds a DSLR-style manual exposure interface to the Remote Viewfinder of the old Samsung Smart Camera App for Android (version 1.4.0_180703). The repository holds only the new interface and the scripts that add it to a copy of the APK supplied by the user.

## Hard rules

- **Never commit, upload or paste anything from the original app**: APKs, `.dex`, `.jar` or `.smali` files, decompiled code, icons, sounds or texts. Do not weaken `.gitignore` to get around this.
- Never publish a built APK, including in GitHub releases.
- Do not download the original APK. If you need it and it was not provided, ask for it.
- Do not add camera brand logos, or icons or artwork copied from another manufacturer.
- Do not claim that something works on real hardware unless a person tested it there.

## Layout

| Path | Role |
| --- | --- |
| `src/.../ReflexHud.java` | the whole interface: geometry, drawing, touch dial, state |
| `src/.../Review.java` | finds the photo to show after a shot, in a JPEG or a RAW file |
| `src/.../LiveView.java` | draws the live view and picks the large stream |
| `src/.../LiveDelay.java` | measures the delay in the phone, from the lines the player logs for each frame |
| `src/.../WifiKeeper.java` | keeps the process on the camera's Wi-Fi |
| `src/.../StreamReset.java` | clears the static state of the video player before a session |
| `src/.../Journal.java` | copies the app's log to a text file, with private data masked |
| `tools/patch.py` | adds the hooks to the decoded app and makes the needed members public |
| `tools/recolor.py` | turns the blue "pressed" icons orange in the decoded app |
| `tools/manifest.py` | widens `configChanges` in the compiled manifest |
| `build.sh` | decodes, patches, compiles, assembles and signs |
| `build/`, `dist/` | generated and ignored by git |

## Commands

```bash
# full build, needs the user's own APK (its SHA-256 is checked)
./build.sh path/to/original.apk

# quick checks that work without the APK
bash -n build.sh
PYTHONDONTWRITEBYTECODE=1 python3 tools/patch.py       # prints its usage and exits with 1
```

There is no automated test suite. The Java code compiles only against classes extracted from the patched app, so without the APK it cannot be compiled. Say so instead of reporting the change as verified.

## How it works

`patch.py` adds these calls to the original app:

- `ReflexHud.attach()` at the end of `LiveShutter.initLayout()`: puts the interface over the freshly inflated layout
- `ReflexHud.adjust()` in `LiveShutter.screenConfigChange()`: fits the live image in the space left free
- `ReflexHud.styleDialog()` at the end of `CustomDialogListMenu.onCreate()`: colours the pick lists
- `LiveShutter.hudFocusing()`, added by `patch.py`, instead of `actionStart()` at the start of a touch AF: same thing without the loading window
- `StreamReset.begin()` in `LiveShutter.onCreate()`, right after `FFmpegJNI.construct()`
- `LiveView.draw()` at the start of `FFmpegScreen.drawScreen()`, on the player thread. When it returns 1 the original code draws the frame
- `Review.shotDone()` at the end of `DeviceController.shotAct()`: records what the camera answered
- `Review.fetch()` in `ShotPrepareTask.doInBackground()` and `Review.saved()` in `Graph.getThumbnail()`: get the photo after a shot. `fetch()` runs before the live view starts again, so keep its deadline short
- `Journal.start()` in `Main.onCreate()` and `PullService.onCreate()`: starts the journal and `WifiKeeper`

Things to know before changing `ReflexHud.java`:

- The original buttons are moved into the interface, not recreated. Views that are no longer shown are detached but kept, because the original activity still calls `setVisibility()` and `setEnabled()` on them.
- The original code may update its buttons from a background thread. `ReflexHud.requestLayout()` and `invalidateChildInParent()` hand these changes to the main thread; without them Android stops the app.
- Code called by Android (layout, drawing, touch, timers) goes through `fail()`: on an error the original screen comes back and the connection stays up.
- Settings are sent with `LiveShutter.doAction()`, using the ids at the top of the class (`TV`, `AV`, `EV`, `ISO`, `MODE`). Keep the camera protocol, shutter, autofocus and recording logic in the original app.
- Call `busy()` before sending a setting, and `prepare()` before opening a dial or a list. They follow the original app's own checks.
- `Geo` computes the layout for four cases: phone upright or on its side, with the camera level or turned. Check all four when you change it.
- If the camera does not support manual control, `attach()` and `adjust()` must do nothing, so that the original screen stays in place.
- To use another private member of `LiveShutter`, add the field to the list in `patch.py`, or add a public `hud...` wrapper for a method.

## Code constraints

- The app runs from Android 4.2 (API 17). The code is compiled against API 23, so guard any call newer than API 17.
- Java 8 syntax at most. **No lambdas or method references**: the dex compiler rejects them for this API level. Use anonymous classes.
- Keep types newer than API 17 in a nested class that old phones never load, as in `WifiKeeper`.
- Anything new written to the log must go through `Journal.mask()` safely: no position, password, address or network name in a form it does not catch.
- No new runtime dependencies.
- Sizes are in dp, converted with `px()` or `dp()`. Do not hard-code pixels.
- Text shown to the user goes through `tr(french, english)`.
- `patch.py` also changes a few instructions of the native player (frame format, queue length, frames shown at once). Each one is found by a byte pattern that must match exactly once. It also adds options to the player's command line: one decoding thread, and a log line for each frame received and shown. `Journal` hands these lines to `LiveDelay` and leaves them out of the file.
- `patch.py` must fail loudly when an anchor is missing. Keep its assertions.
- Do not rewrite `.9.png` files in `recolor.py`: they would lose their stretch data.
- Pin every tool downloaded by `build.sh` to a version and a SHA-256.

## Commits

Use [Conventional Commits 1.0.0](https://www.conventionalcommits.org/en/v1.0.0/), as described in [CONTRIBUTING.md](CONTRIBUTING.md#commit-messages). For example: `fix(hud): keep the dial open while the camera is busy`.

- One logical change per commit.
- Do not rewrite published history, and do not push to `main` unless you were asked to.
- Documentation, comments, script messages and commit messages are in English.
- Update the README when behaviour, requirements or limits change.
