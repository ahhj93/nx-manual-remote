#!/usr/bin/env python3
"""Prints what CHANGELOG.md says about a version, for the page of its release.

    tools/release_notes.py 1.1.0

Stops with an error when the version has no text there.
"""
import pathlib
import sys

CHANGELOG = pathlib.Path(__file__).resolve().parent.parent / "CHANGELOG.md"


def notes(text, version):
    """The lines under "## version", up to the next version."""
    found = None
    for line in text.splitlines():
        if line.startswith("## "):
            if found is not None:
                break
            if line[3:].strip() == version:
                found = []
        elif found is not None:
            found.append(line)
    return "\n".join(found or []).strip()


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    said = notes(CHANGELOG.read_text(encoding="utf-8"), sys.argv[1])
    if not said:
        sys.exit("CHANGELOG.md says nothing about version %s: add it under a line \"## %s\"." % (sys.argv[1], sys.argv[1]))
    print(said)
