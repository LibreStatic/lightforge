"""Read-only loopback WebDAV fixture for RepairPickerDeviceTest on the Android emulator."""

from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
import re


def damage_config(video):
    tag = video.index(b"avcC")
    length = int.from_bytes(video[tag - 4:tag], "big")
    broken = bytearray(video)
    broken[tag + 4:tag + length - 4] = bytes(length - 8)
    broken[tag + 8] = 254
    return broken


ROOT = Path(__file__).resolve().parents[2]
VIDEO = (ROOT / "app/src/androidTest/assets/motion_fixture.mp4").read_bytes()
FILES = {"/Camera/other.mp4": VIDEO, "/Camera/broken.mp4": damage_config(VIDEO)}


def describe(path):
    kind = "" if path in FILES else "<D:collection/>"
    length = len(FILES.get(path, b""))
    return (
        f"<D:response><D:href>{path}</D:href><D:propstat><D:prop>"
        f"<D:resourcetype>{kind}</D:resourcetype><D:getcontentlength>{length}</D:getcontentlength>"
        "<D:getlastmodified>Tue, 20 Jan 2026 12:12:00 GMT</D:getlastmodified>"
        "</D:prop></D:propstat></D:response>"
    )


class Camera(BaseHTTPRequestHandler):
    def send(self, code, data, **headers):
        self.send_response(code)
        for key, value in headers.items():
            self.send_header(key, value)
        self.send_header("Content-Length", len(data))
        self.end_headers()
        self.wfile.write(data)

    def do_PROPFIND(self):
        name = self.path.rstrip("/") or "/"
        folders = {"/": ["/Camera/"], "/Camera": list(FILES)}
        if name not in folders and name not in FILES:
            return self.send(404, b"")
        children = folders.get(name, []) if self.headers.get("Depth") == "1" else []
        entries = "".join(describe(path) for path in [self.path, *children])
        xml = f'<?xml version="1.0"?><D:multistatus xmlns:D="DAV:">{entries}</D:multistatus>'
        self.send(207, xml.encode(), **{"Content-Type": "application/xml"})

    def do_GET(self):
        if self.path not in FILES:
            return self.send(404, b"")
        data = FILES[self.path]
        match = re.fullmatch(r"bytes=([0-9]+)-([0-9]*)", self.headers.get("Range", ""))
        if not match:
            return self.send(200, data)
        start = int(match[1])
        end = min(len(data) - 1, int(match[2] or len(data) - 1))
        if start > end:
            return self.send(416, b"")
        self.send(206, data[start:end + 1], **{
            "Content-Range": f"bytes {start}-{end}/{len(data)}",
            "Content-Type": "video/mp4",
        })


if __name__ == "__main__":
    with ThreadingHTTPServer(("127.0.0.1", 23947), Camera) as server:
        server.serve_forever()
