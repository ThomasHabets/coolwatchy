#!/usr/bin/env python3
"""Generate the firmware boot label from the checked-out Git revision."""

import os
from pathlib import Path
import re
import subprocess
import sys

FIRMWARE = Path(__file__).resolve().parents[1]


def git(*args, check=True):
    return subprocess.run(
        ["git", *args], cwd=FIRMWARE, check=check,
        stdout=subprocess.PIPE, stderr=subprocess.DEVNULL,
    ).stdout.rstrip(b"\n")


def main(metadata=None):
    release_tag = os.environ.get("WATCHY_RELEASE_TAG")
    if release_tag:
        if not re.fullmatch(r"v[0-9]+\.[0-9]+\.[0-9]+", release_tag):
            raise SystemExit("Release tag must use vX.Y.Z (for example v1.2.3)")
        if git("rev-parse", f"refs/tags/{release_tag}^{{commit}}") != git("rev-parse", "HEAD"):
            raise SystemExit("Release tag does not point to HEAD")
        revision = release_tag.encode()
    else:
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
    if metadata is not None:
        metadata.parent.mkdir(parents=True, exist_ok=True)
        metadata.write_bytes(revision + (b"\ndirty\n" if dirty else b"\n"))


if __name__ == "__main__":
    main(Path(sys.argv[1]) if len(sys.argv) > 1 else None)
