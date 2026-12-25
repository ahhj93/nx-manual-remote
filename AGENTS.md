# AGENTS.md

Instructions for AI coding agents working in this repository. Human contributors should start with [CONTRIBUTING.md](CONTRIBUTING.md); its rules apply to agents too.

## What this project is

NX Manual Remote adds a DSLR-style manual exposure interface to the Remote Viewfinder of the old Samsung Smart Camera App for Android (version 1.4.0_180703). It also gives the other screens the same look. The repository holds only our own code, layouts and icons, and the scripts that add them to a copy of the APK supplied by the user.

`app/` is a second version: a standalone app with the same interface, written from scratch. See [Standalone app](#standalone-app). The other sections are about the modified app.

## Hard rules

- **Never commit, upload or paste anything from the original app**: APKs, `.dex`, `.jar` or `.smali` files, decompiled code, layouts, icons, sounds or texts. The files of `res/` are written from scratch: do not paste original ones there. Do not weaken `.gitignore` to get around this.
- Never publish a built APK of the modified app, including in GitHub releases. An APK of `app/` holds only our own work: it can be released when the maintainer asks for it.
- Never commit a signing key or its password.
- Do not download the original APK. If you need it and it was not provided, ask for it.
- Do not add camera brand logos, or icons or artwork copied from another manufacturer.
- The pictures of `docs/images/` must show our own interface only. The frame around the thumbnail, the default thumbnail and the focus frame come from the original app: replace them before taking a picture.
- Do not claim that something works on real hardware unless a person tested it there.

## Layout

| Path | Role |
| --- | --- |
| `src/.../ReflexHud.java` | the interface: geometry, drawing, touch dial, strips of choices, state |
| `src/.../Choice.java` | turns a value of the camera into an icon, a short text and a name |
| `src/.../Glyph.java` | the icons of the settings, as vectors on a grid of 24 |
| `src/.../Review.java` | finds the photo to show after a shot, in a JPEG or a RAW file |
| `src/.../LiveView.java` | draws the live view and picks the large stream |
| `src/.../LiveDelay.java` | measures the delay in the phone, from the lines the player logs for each frame |
| `src/.../WifiKeeper.java` | keeps the process on the camera's Wi-Fi |
| `src/.../StreamReset.java` | clears the static state of the video player before a session |
| `src/.../Journal.java` | copies the app's log to a text file, with private data masked |
| `src/.../look/Look.java` | what the layouts of `res/` cannot do alone in the other screens |
| `res/` | layouts, styles, icons and texts of the other screens |
| `tools/patch.py` | adds the hooks to the decoded app and makes the needed members public |
| `tools/recolor.py` | turns the blue "pressed" icons orange in the decoded app |
| `tools/theme.py` | puts `res/` into the decoded app, sets the themes and widens `configChanges` in the manifest |
| `tools/icons.py` | draws `res/drawable-xxhdpi/`; run it after changing an icon (needs pycairo) |
| `build.sh` | decodes, patches, compiles, assembles and signs |
| `build/`, `dist/` | generated and ignored by git |

## Commands

```bash
# full build, needs the user's own APK (its SHA-256 is checked)
./build.sh path/to/original.apk

# quick checks that work without the APK
bash -n build.sh
PYTHONDONTWRITEBYTECODE=1 python3 tools/patch.py       # prints its usage and exits with 1
for f in $(find res -name '*.xml'); do python3 -c "import sys, xml.dom.minidom as m; m.parse(sys.argv[1])" "$f"; done
```

There is no automated test suite. The Java code compiles only against classes extracted from the patched app, so without the APK it cannot be compiled. Say so instead of reporting the change as verified.

## How it works

`patch.py` adds these calls to the original app:

- `ReflexHud.attach()` at the end of `LiveShutter.initLayout()`: puts the interface over the freshly inflated layout
- `ReflexHud.adjust()` in `LiveShutter.screenConfigChange()`: fits the live image in the space left free
- `ReflexHud.styleDialog()` at the end of `CustomDialogListMenu.onCreate()`: shows a list of the original app as a strip of choices, or only colours it when the interface is off
- `LiveShutter.hudWaiting()`, added by `patch.py`, instead of `actionStart()` at the start of a touch AF and of every setting: same thing without the loading window. `ReflexHud.calm()` keeps the tiles from greying during such a short wait
- `LiveShutter$TimerTaskRun` sends `ReleaseSelfTimer` (13) instead of an autofocus (9, 10 or 12) when the first frame arrives. The end of that action finishes the start of the session, so one action must be sent there. Do not bring the autofocus back: when it fails, the NX3000 answers error 501 and leaves the remote viewfinder
- `StreamReset.begin()` in `LiveShutter.onCreate()`, right after `FFmpegJNI.construct()`
- `LiveView.draw()` at the start of `FFmpegScreen.drawScreen()`, on the player thread. When it returns 1 the original code draws the frame
- `Review.shotDone()` at the end of `DeviceController.shotAct()`: records what the camera answered
- `Review.fetch()` in `ShotPrepareTask.doInBackground()` and `Review.saved()` in `Graph.getThumbnail()`: get the photo after a shot. `fetch()` runs before the live view starts again, so keep its deadline short
- `Journal.start()` in `Main.onCreate()` and `PullService.onCreate()`: starts the journal and `WifiKeeper`

It also adds calls to `Look` in the other screens. Each one only changes how something looks and catches its own errors, so that the screen stays as the app left it when one fails.

Things to know before changing `res/`:

- A file of `res/` replaces every variant of the file with the same name in the app (screen sizes, densities), and its resource id stays the same. `theme.py` prints how many it replaced and added.
- The original code looks views up by id and casts them. Keep every id it uses, with a type it accepts, even for a view that is no longer shown.
- `res/values` and `res/values-fr` only replace texts in English and French. Keep the same `%d` and `%s`, and check that the code does not compare the text.
- `values-v21` holds the Material styles and `values` the same names for Android 4. Change both.
- The viewfinder keeps its own theme: only its messages use ours (`android:dialogTheme`).
- The rows of the copy screen are inflated with the application context, which has the light theme of the system: give their views an explicit style.
- The app clears the `src` of its `RecycleImageView` when a row scrolls out. Put a fixed icon in `background`.

Things to know before changing `ReflexHud.java`:

- The original buttons are moved into the interface, not recreated. Views that are no longer shown are detached but kept, because the original activity still calls `setVisibility()` and `setEnabled()` on them.
- The original code may update its buttons from a background thread. `ReflexHud.requestLayout()` and `invalidateChildInParent()` hand these changes to the main thread; without them Android stops the app.
- Code called by Android (layout, drawing, touch, timers) goes through `fail()`: on an error the original screen comes back and the connection stays up.
- Settings are sent with `LiveShutter.doAction()`, using the ids at the top of the class (`TV`, `AV`, `EV`, `ISO`, `MODE`). Keep the camera protocol, shutter, autofocus and recording logic in the original app.
- The strip of choices (`Quick`) stands in for a list of the original app. That list stays open, empty and invisible, because its click listener holds the rules for each setting, and it hides itself once the camera has answered (`Watch` tells). The original code opens a list only when the last one is closed, so opening another one is posted. The last strip stays drawn until then (`leaving`): otherwise the exposure bar flashes between the two.
- Do not scale the canvas of a view before drawing a path: until Android 9 the graphics card draws it at its original size, then enlarges it, and it looks jagged. `Glyph` draws into a bitmap of the final size instead.
- `Choice` must accept any value: the lists come from the camera and change with the model. An unknown value keeps the camera's own words.
- Call `busy()` before sending a setting, and `prepare()` before opening a dial or a list. They follow the original app's own checks.
- `Geo` computes the layout for four cases: phone upright or on its side, with the camera level or turned. Check all four when you change it.
- If the camera does not support manual control, `attach()` and `adjust()` must do nothing, so that the original screen stays in place.
- To use another private member of `LiveShutter`, add the field to the list in `patch.py`, or add a public `hud...` wrapper for a method.

## Standalone app

- **Write `app/` from `docs/PROTOCOL.md` only.** Do not read decompiled code of the original app while working on it, and do not copy anything from it. When something is missing, watch what goes over the network, then add it to the notes.
- Mark as "(seen)" in the notes only what was recorded with a real camera.
- `app/build.sh` builds it and `app/test/test.sh` runs a whole session against `app/test/fake_camera.py`. Both work without the original APK: run them after a change.
- `cam/` must not use Android. Commands go to the camera one at a time, from the thread of `Camera`, with every argument the camera declares and no other.
- Never open or close the live view while the camera takes a photo (`Listener.liveView()`).
- It runs from Android 5 (API 21) and is compiled against API 23: newer calls go through reflection or plain strings, behind a version check. No lambdas here either.
- The key of the released app is not in the repository. Without it, `build.sh` signs with a throwaway key, and Android refuses to install the result over the released app.
- `.github/workflows/app.yml` builds the APK, and publishes a release when it is run by hand with the box ticked: only when the maintainer asks. GitHub runs nothing for a commit whose message holds `[skip ci]`, even in its body. The key is in the secrets of the repository. Never print it, and never give it to a pull request.

## Code constraints

- The app runs from Android 4.2 (API 17). The code is compiled against API 23, so guard any call newer than API 17.
- Java 8 syntax at most. **No lambdas or method references**: the dex compiler rejects them for this API level. Use anonymous classes.
- Keep types newer than API 17 in a nested class that old phones never load, as in `WifiKeeper`.
- Anything new written to the log must go through `Journal.mask()` safely: no position, password, address or network name in a form it does not catch.
- No new runtime dependencies.
- Sizes are in dp, converted with `px()` or `dp()`. Do not hard-code pixels.
- Text shown in the viewfinder goes through `tr(french, english)`. The texts of the other screens are in `res/values` and `res/values-fr`.
- `patch.py` also changes a few instructions of the native player (frame format, queue length, frames shown at once). Each one is found by a byte pattern that must match exactly once. It also adds options to the player's command line: one decoding thread, and a log line for each frame received and shown. `Journal` hands these lines to `LiveDelay` and leaves them out of the file.
- `patch.py` must fail loudly when an anchor is missing. Keep its assertions.
- Do not rewrite `.9.png` files in `recolor.py`: they would lose their stretch data.
- Pin every tool downloaded by `build.sh` to a version and a SHA-256.

## Commits

Use [Conventional Commits 1.0.0](https://www.conventionalcommits.org/en/v1.0.0/), as described in [CONTRIBUTING.md](CONTRIBUTING.md#commit-messages). For example: `fix(hud): keep the dial open while the camera is busy`.

- One logical change per commit.
- Do not rewrite published history, and do not push to `main` unless you were asked to.
- Documentation, comments, script messages and commit messages are in English.
- For an AI-assisted commit, include a `Co-authored-by` trailer whose display name is the full AI model name, including its variant, such as `Co-authored-by: GPT-6 Luna <noreply@openai.com>`. Use the complete model label reported by the runtime; write `unknown` if it is not exposed rather than guessing.
- Update the README when behaviour, requirements or limits change.
