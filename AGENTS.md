# AGENTS.md

Instructions for AI coding agents working in this repository. Human contributors should start with [CONTRIBUTING.md](CONTRIBUTING.md); its rules apply to agents too.

## What this project is

NX Manual Remote is an app for Android and the iPhone that controls Samsung cameras over Wi-Fi, with a DSLR-style manual viewfinder, and copies the photos of their card. It talks to the camera itself. All of it is our own work.

## Hard rules

- **Write the app from `docs/PROTOCOL.md` only.** Do not read decompiled code of an app of Samsung while working on it, and never commit, upload or paste anything from one: APKs, code, layouts, icons, sounds or texts. When something is missing, watch what goes over the network, then add it to the notes.
- Mark as "(seen)" in the notes only what was recorded with a real camera.
- Never commit an APK, a signing key or its password.
- Publish a release only when the maintainer asks.
- Do not add camera brand logos, or icons or artwork copied from another manufacturer.
- Do not claim that something works on real hardware unless a person tested it there.

## Layout

| Path | Role |
| --- | --- |
| `app/` | the app for Android; [its page](app/README.md#how-it-is-made) says what each file does |
| `shared/src/commonMain/.../cam/` | the dialogue with the camera, without Android nor Java |
| `shared/src/commonMain/.../app/` | what both apps do: `Link.kt`, the connection; `Stream.kt`, the live view; what is behind each page. `Device` and `Network` are what each phone does its own way |
| `shared/src/commonMain/.../page/` | the pages of both apps, drawn with `Pen` too. `Front` chooses which one is on the screen; `HomePage`, `CardPage` and `OptionsPage` are a `Sheet`, that scrolls, on which a `Builder` puts words and buttons below one another. `FinderPage` shows the viewfinder, `ViewerPage` a photo. `Front.Host` and `Scene.View` are what each phone does its own way |
| `shared/src/commonMain/.../screen/` | the viewfinder of both apps, drawn with `Pen`: a `Paper.kt` for each phone. `Viewfinder.kt` places everything and follows the finger; its parts are `ExposureBar`, `Dial`, `Tile`, `Strip`, `Magnifier`, `FocusFrame` and `ReviewPane`, which share a `Stage`. `Card.kt`, what the page of the photos on the card says |
| `shared/src/jvmMain/` | what it needs from the system, for Android |
| `shared/src/appleMain/` | the same for the iPhone, and for the Mac that runs the tests |
| `shared/src/commonTest/` | run on a Mac by `ios/test.sh`: a short session; `Rehearsal.kt`, the whole app as a finger uses it, on a phone that only exists there; and `Sitting.kt`, its viewfinder. `app/test/test.sh app` and `screen` run them too |
| `ios/src/` | the app for the iPhone: Kotlin, with Compose Multiplatform. Built by GitHub on a Mac; [its page](ios/README.md#how-it-is-made) says what each file does |
| `ios/bundle/` | the description of the app, its icon and its fonts (Roboto and Roboto Condensed, Apache 2.0) |
| `ios/bundle.sh`, `ios/simulator.sh` | makes the unsigned `.ipa`, with the version of `app/AndroidManifest.xml`; runs the app in the simulator with the fake camera and takes screenshots. The pictures of the iPhone in the README are made by a run of `ios.yml` with `pictures` |
| `shared/build.sh` | compiles both; the two scripts below call it |
| `app/build.sh` | builds the APK |
| `app/test/` | the fake camera, and a whole session against it |
| `docs/PROTOCOL.md` | how the cameras talk |
| `docs/` | the site, made with Zensical: `index.md`, `guide.md`, `install.md`, `cameras.md`, `help.md`, `license.md`, which repeats `LICENSE`. Its texts and pictures are under CC BY 4.0 (`LICENSE-docs`), the code under MIT. `PROTOCOL.md` is one of its pages. Update it with the README when behaviour, requirements or limits change |
| `.github/workflows/app.yml` | tests the app, builds the APK, publishes the releases with both apps |
| `.github/workflows/ios.yml` | tests the shared code on a Mac, runs the app in the simulator, builds the `.ipa` |
| `zensical.toml`, `.github/workflows/site.yml` | the settings of the site; builds it, and publishes it from `main` |
| `CHANGELOG.md` | what changes for users; the release gets the text of its version |
| `tools/ai_stats.py` | updates the table of the README |
| `tools/scenes.py` | draws the landscapes of the pictures of the README, for the fake camera |
| `tools/release_notes.py` | takes the text of a version out of the changelog |
| `app/build/` | generated and ignored by git |

## Commands

```bash
app/build.sh          # app/build/nx-manual-remote.apk
app/test/test.sh      # a whole session; also takes the options of app/test/fake_camera.py
app/test/test.sh app  # the whole app: the pages, the connection, the live view, photos and copy; then the same options
app/test/test.sh screen  # what the viewfinder shows and what a finger does there; then the same options
zensical build --strict  # the site, in site/; the workflow says which version to install
```

Run them after a change. The tests of the pages and of the viewfinder look at their words, at their places and at what a touch does, not at the drawings: nothing tests how it looks, so say so instead of reporting a change there as verified. For the iPhone, look at the screenshots of the workflow.

## Things to know

- `cam/`, `screen/`, `app/` and `page/` must use neither Android nor Java, only `System.kt`: the iPhone uses them too. What both apps do belongs there, not in `app/src/` or `ios/src/`. Commands go to the camera one at a time, from the thread of `Camera`, with every argument the camera declares and no other.
- Never open or close the live view while the camera takes a photo (`Listener.liveView()`).
- Greet the camera once, and always say goodbye. An attempt to connect that nobody wants any more must stop at once.
- `Choice` must accept any value: the lists come from the camera and change with the model. An unknown value keeps the camera's own words.
- A page has no views: what can be touched or read on it is an `Item` with its words, which `spots()` gives to TalkBack and VoiceOver. An item without words is not heard.
- Do not scale the canvas of a view before drawing a path: until Android 9 the graphics card draws it at its original size, then enlarges it, and it looks jagged. `Glyph` asks for a `Pen.stamp()` instead, which the `Paper.kt` of Android draws into a bitmap of the final size.
- Without the key of the released app, `build.sh` signs with a throwaway key, and Android refuses to install the result over the released app.
- The workflow publishes a release when it is run by hand with the box ticked. The key is in the secrets of the repository. Never print it, and never give it to a pull request.

## Code constraints

- The app runs from Android 5 (API 21) and is compiled against API 23: newer calls go through reflection or plain strings, behind a version check.
- No runtime dependencies, except the library of Kotlin, of which `app/shrink.pro` only keeps what is used.
- Some functions of that library need Android 8, and `dx` then stops with "invokedynamic requires --min-sdk-version >= 26". Use something else: `cut()` instead of `split()`, `ArrayList` instead of `ArrayDeque`, `values()` instead of `entries`.
- Sizes are in dp. Do not hard-code pixels.
- Text shown to the user goes through `tr(french, english)`.
- `shared/build.sh` makes a class of each lambda and keeps methods out of interfaces, which old Android versions do not know. Keep its options.
- Never write a password or a position to the journal.

## Commits

Use [Conventional Commits 1.0.0](https://www.conventionalcommits.org/en/v1.0.0/), as described in [CONTRIBUTING.md](CONTRIBUTING.md#commit-messages). For example: `fix(hud): keep the dial open while the camera is busy`.

- One logical change per commit.
- Do not rewrite published history, and do not push to `main` unless you were asked to.
- Documentation, comments, script messages and commit messages are in English.
- For an AI-assisted commit, include a `Co-authored-by` trailer whose display name is the full AI model name, including its variant, such as `Co-authored-by: GPT-6 Luna <noreply@openai.com>`. Use the complete model label reported by the runtime; write `unknown` if it is not exposed rather than guessing.
- Update the README when behaviour, requirements or limits change, and `CHANGELOG.md` when users will notice.
