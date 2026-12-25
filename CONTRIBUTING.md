# Contributing to NX Manual Remote

Thanks for helping out! Bug reports, camera and phone test results, and code changes are all welcome.

## Ground rules

- **Never commit anything taken from the original app.** That means no APK (original or modified), no decompiled code, no smali, and no Samsung layouts, icons, sounds or texts. This includes issues, pull requests and releases.
- Do not use camera brand logos, or copy another manufacturer's icons or artwork.
- By contributing, you agree that your work is released under the [MIT license](LICENSE).

## Reporting a bug

Please include:

- your camera model and firmware version
- your phone model and Android version
- the shooting mode (Auto, P, A, S or M) and whether the phone was upright or on its side
- what you did, what you expected and what happened, with a screenshot if you can

A report that everything works on a given camera and phone is just as useful.

## Setting up

Install the tools listed in the [README](README.md), get your own copy of the original APK, then run:

```bash
./build.sh path/to/original.apk
```

The result is `dist/nx-manual-remote.apk`.

## Before you open a pull request

1. Create a branch from `main`.
2. Keep each pull request to one topic.
3. Check that `./build.sh` completes without errors.
4. If you changed the interface, try it in portrait and landscape, and attach screenshots.
5. Say which camera and phone you tested on. If you could not test on real hardware, say so.
6. Update the README when behaviour, requirements or limits change.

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

- `hud`: the interface, `ReflexHud.java`
- `patch`: the hooks, `tools/patch.py`
- `look`: the other screens, `res/`, `Look.java` and `tools/theme.py`
- `icons`: the recolouring, `tools/recolor.py`, and our own icons, `tools/icons.py`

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

The README workflow counts commits with a co-author address recognized as an AI provider address and the added and removed lines in their complete diffs.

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
