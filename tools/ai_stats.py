#!/usr/bin/env python3
"""Update the AI-assisted commit totals in README.md."""

import re
import subprocess
from pathlib import Path


START = "<!-- ai-stats:start -->"
END = "<!-- ai-stats:end -->"
AI_COAUTHOR_EMAILS = {
    "noreply@openai.com",
    "codex@openai.com",
    "noreply@anthropic.com",
}
COAUTHOR_TRAILER = re.compile(
    r"(?im)^Co-authored-by:[ \t]*(?P<name>\S(?:.*\S)?)[ \t]*<(?P<email>[^<>]+)>[ \t]*$"
)
README = Path(__file__).resolve().parents[1] / "README.md"


def git(*args):
    return subprocess.check_output(
        ["git", *args], text=True, encoding="utf-8", errors="replace"
    )


def ai_commits_by_coauthor():
    commits_by_coauthor = {}
    fields = git("log", "--format=%H%x00%B%x00", "HEAD").split("\0")
    for index in range(0, len(fields) - 1, 2):
        commit = fields[index].strip()
        message = fields[index + 1]
        if not commit:
            continue
        coauthors = set()
        for coauthor in COAUTHOR_TRAILER.finditer(message):
            if coauthor.group("email").lower() in AI_COAUTHOR_EMAILS:
                coauthors.add(coauthor.group("name").strip())
        for name in coauthors:
            commits_by_coauthor.setdefault(name, []).append(commit)
    return commits_by_coauthor


def changed_lines(commit):
    output = git("show", "--no-renames", "--format=", "--numstat", commit)
    added = 0
    removed = 0
    for line in output.splitlines():
        columns = line.split("\t", 2)
        if len(columns) < 3:
            continue
        if columns[0].isdigit():
            added += int(columns[0])
        if columns[1].isdigit():
            removed += int(columns[1])
    return added, removed


def main():
    commits_by_coauthor = ai_commits_by_coauthor()

    contents = README.read_bytes().decode("utf-8")
    newline = "\r\n" if "\r\n" in contents else "\n"
    rows = [
        START,
        "| AI co-author | Commits | Lines added | Lines removed |",
        "| --- | ---: | ---: | ---: |",
    ]
    for name in sorted(commits_by_coauthor, key=str.casefold):
        added = 0
        removed = 0
        commits = commits_by_coauthor[name]
        for commit in commits:
            commit_added, commit_removed = changed_lines(commit)
            added += commit_added
            removed += commit_removed
        display_name = name.replace("|", r"\|")
        rows.append(
            f"| {display_name} | {len(commits)} | {added} | {removed} |"
        )
    if not commits_by_coauthor:
        rows.append("| — | 0 | 0 | 0 |")
    rows.append(END)
    replacement = newline.join(rows)
    pattern = re.compile(
        r"(?m)^"
        + re.escape(START)
        + r"\r?\n.*?^"
        + re.escape(END)
        + r"\r?$",
        re.DOTALL,
    )
    updated, count = pattern.subn(lambda _match: replacement, contents)
    if count != 1:
        raise SystemExit("README.md must contain exactly one AI stats block")
    if updated != contents:
        with README.open("w", encoding="utf-8", newline="") as readme:
            readme.write(updated)


if __name__ == "__main__":
    main()
