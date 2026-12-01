#!/usr/bin/env python3
"""Writes the release notes for ONE version: its section of docs/RELEASE_NOTES.md
(or .github/release-notes/v<version>.md when that exists) plus a compare link.

Usage: release_notes.py <version> <previous tag or ""> <output file>
"""
import os, re, sys

version, prev_tag, out = sys.argv[1], sys.argv[2], sys.argv[3]
override = f".github/release-notes/v{version}.md"
if os.path.exists(override):
    body = open(override, encoding="utf-8").read().strip() + "\n"
else:
    text = open("docs/RELEASE_NOTES.md", encoding="utf-8").read()
    sections = re.split(r"(?m)^(?=## What's new in )", text)
    mine = [s.strip() for s in sections if re.match(rf"## What's new in {re.escape(version)}\s*$", s.splitlines()[0] if s else "")]
    body = (mine[0] if mine else f"## What's new in {version}") + "\n"
    if prev_tag:
        body += f"\n**Full Changelog**: https://github.com/{os.environ.get('GITHUB_REPOSITORY', 'qxmcu/ios-keyboard-android')}/compare/{prev_tag}...v{version}\n"
open(out, "w", encoding="utf-8").write(body)
print(body)
