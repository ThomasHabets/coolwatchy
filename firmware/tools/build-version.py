#!/usr/bin/env python3
"""Generate the firmware boot label from the checked-out Git revision."""

from pathlib import Path
import subprocess

FIRMWARE = Path(__file__).resolve().parents[1]


def git(*args, check=True):
    return subprocess.run(
        ["git", *args], cwd=FIRMWARE, check=check,
        stdout=subprocess.PIPE, stderr=subprocess.DEVNULL,
    ).stdout.rstrip(b"\n")


def main():
    revision = git("describe", "--tags", "--exact-match", "HEAD", check=False)
    if not revision:
        revision = git("rev-parse", "--short", "HEAD")
    dirty = bool(git("status", "--porcelain", "--untracked-files=normal"))
    # Encode Git's bytes without allowing tag punctuation into the C++ syntax.
    literal = "".join(f"\\{byte:03o}" for byte in revision)
    header = FIRMWARE / "BuildVersion.generated.h"
    source = (f'#define WATCHY_BUILD_VERSION "{literal}"\n'
              f'#define WATCHY_BUILD_DIRTY {int(dirty)}\n')
    if not header.exists() or header.read_text() != source:
        header.write_text(source)


if __name__ == "__main__":
    main()
