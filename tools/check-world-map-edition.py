#!/usr/bin/env python3
"""Checks that the planet edition pinned in OfflineMapCatalog.World is still published.

Protomaps deletes daily builds after about a week, so the app pins a build the publisher keeps (the last
one of a basemap version). Run this before a release: it compares the pinned size and BLAKE3 with the
publisher's index and asks the server for the first byte of the file. Standard library only.
"""
import json
import pathlib
import re
import sys
import urllib.request

CATALOG = pathlib.Path(__file__).resolve().parent.parent / (
    "feature/places/src/main/kotlin/com/librestatic/lightforge/feature/places/OfflineMapPackage.kt"
)
INDEX = "https://build-metadata.protomaps.dev/builds.json"
AGENT = {"User-Agent": "lightforge-edition-check"}


def main() -> int:
    block = CATALOG.read_text().split("val World =", 1)[1]
    url = re.search(r'"(https://build\.protomaps\.com/(\d{8}\.pmtiles))"', block)
    size = int(re.search(r"(\d{9,})L", block).group(1))
    blake3 = re.search(r'"([0-9a-f]{64})"', block).group(1)
    with urllib.request.urlopen(urllib.request.Request(INDEX, headers=AGENT), timeout=30) as response:
        builds = {build["key"]: build for build in json.load(response)}
    build = builds.get(url.group(2))
    if build is None:
        print(f"{url.group(2)} is no longer in the publisher index")
        return 1
    if build["size"] != size or build.get("b3sum") != blake3:
        print(f"{url.group(2)}: pinned size or BLAKE3 differs from the index: {build}")
        return 1
    request = urllib.request.Request(url.group(1), headers={**AGENT, "Range": "bytes=0-0"})
    with urllib.request.urlopen(request, timeout=30) as response:
        if response.status != 206 or response.headers.get("Content-Range") != f"bytes 0-0/{size}":
            print(f"{url.group(1)}: unexpected answer {response.status} {response.headers.get('Content-Range')}")
            return 1
    print(f"{url.group(2)} (basemap {build['version']}, {size} bytes) is published and matches the pin")
    return 0


if __name__ == "__main__":
    sys.exit(main())
