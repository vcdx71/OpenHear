#!/usr/bin/env python3
"""Extract release 'What's New' notes for a git tag.

Priority:
1. Matching `## vX.Y.Z` (or `## [X.Y.Z]`) section in CHANGELOG.md.
2. Matching `vX.Y.Z` bullet under `## Version History` in README.md.
3. Non-merge git commit subjects since the previous `v*` tag.
"""

from __future__ import annotations

import argparse
import pathlib
import re
import subprocess
import sys


def git_output(*args: str) -> str:
    res = subprocess.run(
        ["git", *args],
        capture_output=True,
        text=True,
        check=False,
    )
    return res.stdout.strip() if res.returncode == 0 else ""


def find_previous_tag(tag: str) -> str | None:
    tags = [t.strip() for t in git_output("tag", "--list", "v*", "--sort=-v:refname").splitlines() if t.strip()]
    if tag in tags:
        idx = tags.index(tag)
        if idx + 1 < len(tags):
            return tags[idx + 1]
        return None
    # Tag may not exist locally yet (preview run); return latest tag != tag
    for t in tags:
        if t != tag:
            return t
    return None


def extract_from_changelog(changelog_path: pathlib.Path, tag: str) -> str | None:
    if not changelog_path.is_file():
        return None
    text = changelog_path.read_text(encoding="utf-8")
    ver = tag.lstrip("v")
    base_ver = ver.split("-", 1)[0]

    candidates = [re.escape(tag), re.escape(ver)]
    if base_ver != ver:
        candidates.extend([re.escape(f"v{base_ver}"), re.escape(base_ver)])

    heading_pattern = re.compile(
        r"^##\s+\[?(?:" + "|".join(candidates) + r")\]?(?:\s|$|\()",
        re.IGNORECASE,
    )

    lines = text.splitlines()
    start_idx: int | None = None
    for i, line in enumerate(lines):
        if heading_pattern.match(line.strip()):
            start_idx = i + 1
            break
    if start_idx is None:
        return None

    collected: list[str] = []
    for line in lines[start_idx:]:
        if line.startswith("## "):
            break
        collected.append(line)

    body = "\n".join(collected).strip()
    return body or None


def extract_from_readme(readme_path: pathlib.Path, tag: str) -> str | None:
    if not readme_path.is_file():
        return None
    text = readme_path.read_text(encoding="utf-8")
    ver = tag.lstrip("v").split("-", 1)[0]
    pattern = re.compile(
        rf"^-\s+\*\*[^*]*`v{re.escape(ver)}`[^*]*\*\*\s*(?:[—–-]\s*)?(.*)$",
        re.MULTILINE,
    )
    match = pattern.search(text)
    if not match:
        return None
    summary = match.group(1).strip()
    return f"- {summary}" if summary else None


def extract_from_git_log(tag: str, prev_tag: str | None) -> str | None:
    rev_range = f"{prev_tag}..{tag}" if prev_tag else tag
    raw = git_output("log", rev_range, "--no-merges", "--pretty=format:- %s (%h)")
    lines = [line.strip() for line in raw.splitlines() if line.strip()]
    if not lines:
        return None
    return "\n".join(lines)


def main() -> int:
    parser = argparse.ArgumentParser(description="Extract What's New notes for an OpenHear release tag.")
    parser.add_argument("--tag", required=True, help="Release tag (e.g. v1.4.1)")
    parser.add_argument("--prev-tag", default=None, help="Previous release tag (auto-detected if omitted)")
    parser.add_argument("--changelog", default="CHANGELOG.md", help="Path to CHANGELOG.md")
    parser.add_argument("--readme", default="README.md", help="Path to README.md")
    parser.add_argument("--repo", default="", help="GitHub owner/repo for Full Changelog link")
    parser.add_argument("--include-compare", action="store_true", help="Print Full Changelog link at the end")
    parser.add_argument("--compare-only", action="store_true", help="Print only the Full Changelog markdown line")
    args = parser.parse_args()

    tag = args.tag
    prev_tag = args.prev_tag if args.prev_tag is not None else find_previous_tag(tag)

    compare_line = ""
    if args.repo:
        if prev_tag:
            compare_line = f"**Full Changelog**: https://github.com/{args.repo}/compare/{prev_tag}...{tag}"
        else:
            compare_line = f"**Full Changelog**: https://github.com/{args.repo}/commits/{tag}"

    if args.compare_only:
        if compare_line:
            sys.stdout.write(compare_line + "\n")
        return 0

    notes = (
        extract_from_changelog(pathlib.Path(args.changelog), tag)
        or extract_from_readme(pathlib.Path(args.readme), tag)
        or extract_from_git_log(tag, prev_tag)
        or "- Maintenance release."
    )

    out = [notes]
    if args.include_compare and compare_line:
        out.append("\n" + compare_line)

    sys.stdout.write("\n".join(out).rstrip() + "\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
