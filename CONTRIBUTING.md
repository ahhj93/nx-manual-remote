# Contributing to NX Manual Remote

Thanks for helping out! Bug reports, camera and phone test results, and code changes are all welcome.

## Ground rules

- **Never add anything taken from an app of Samsung.** That means no APK, no decompiled code, and no layouts, icons, sounds or texts. This includes issues and pull requests.
- Do not use camera brand logos, or copy another manufacturer's icons or artwork.
- By contributing, you agree that your work is released under the [MIT license](LICENSE), or under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) for the texts and the pictures of `docs/`.

## Reporting a bug

Please include:

- your camera model and firmware version
- your phone model and Android version
- the Wi-Fi mode of the camera, the shooting mode (Auto, P, A, S or M) and whether the phone was upright or on its side
- what you did, what you expected and what happened, with a screenshot if you can
- the journal of the app: Options, then "Share the journal". Read it before you share it

A report that everything works on a given camera and phone is just as useful.

## Setting up

Install the tools listed in [the page of the app](app/README.md#build-and-test), then run:

```bash
app/build.sh
app/test/test.sh
app/test/test.sh app
app/test/test.sh screen
```

The first makes `app/build/nx-manual-remote.apk`. The others run a whole session with a fake camera: the dialogue alone, the whole app as a finger uses it, then its viewfinder.

## Before you open a pull request

1. Create a branch from `main`.
2. Keep each pull request to one topic.
3. Check that `app/build.sh` and `app/test/test.sh` complete without errors. GitHub runs them too.
4. If you changed the interface, try it in portrait and landscape, and attach screenshots.
5. Say which camera and phone you tested on. If you could not test on real hardware, say so.
6. Update the README when behaviour, requirements or limits change.
7. If people who use the app will notice the change, add a line to [CHANGELOG.md](CHANGELOG.md), under the version that is not released yet, or under a new line `## Unreleased`.

## Commit messages

This project follows [Conventional Commits 1.0.0](https://www.conventionalcommits.org/en/v1.0.0/). Every new commit must use this format:

```
<type>[optional scope][!]: <description>

[optional body]

[optional footer(s)]
```

### Types

| Type | Use it for |
| --- | --- |
| `feat` | a new feature |
| `fix` | a bug fix |
| `docs` | documentation only |
| `style` | formatting that does not change behaviour |
| `refactor` | a code change that neither fixes a bug nor adds a feature |
| `perf` | a performance improvement |
| `test` | adding or fixing tests |
| `build` | the build script, tools or dependencies |
| `ci` | continuous integration |
| `chore` | anything else that does not touch the source |
| `revert` | reverting an earlier commit |

### Scopes

Scopes are optional. Common ones here:

- `app`: the app in general
- `cam`: the dialogue with the camera, `cam/` in `shared/`
- `hud`: the viewfinder screen, `screen/` in `shared/`
- `protocol`: the notes, `docs/PROTOCOL.md`

### Description

- Use the imperative mood: "add", not "added" or "adds".
- Start with a lowercase letter and leave out the final period.
- Keep the first line under 72 characters.

### Breaking changes

Add `!` before the colon, and explain the change in a `BREAKING CHANGE:` footer.

### AI attribution

If AI wrote or materially changed a commit, add a `Co-authored-by` trailer to its commit message. Put the complete model name, including its variant, in the co-author name; use `unknown` if the runtime does not expose it.

```
Co-authored-by: GPT-6 Luna <noreply@openai.com>
```

The README workflow groups commits by AI co-author name and counts the added and removed lines in each complete diff.

### Examples

```
feat(hud): add a grid overlay to the live view
```

```
fix(hud): keep the dial open while the camera is busy
```

```
build!: require JDK 21

BREAKING CHANGE: older JDKs can no longer build the project.
```
