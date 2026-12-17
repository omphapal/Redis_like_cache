"""Disposable loopback-only Studio integration fixture. Uses no existing instance."""
from contextlib import contextmanager
import os
from pathlib import Path
import re
from socket import socket, create_connection, IPPROTO_TCP, TCP_NODELAY
import subprocess
from tempfile import TemporaryDirectory
import time
from playwright.sync_api import sync_playwright

JAR = Path(__file__).resolve().parents[1] / "dist/omcache-server.jar"
HOST = "127.0.0.1"


def frame(*items):
    parts = [x if isinstance(x, bytes) else str(x).encode() for x in items]
    return b"*%d\r\n" % len(parts) + b"".join(
        b"$%d\r\n" % len(x) + x + b"\r\n" for x in parts
    )


class Server:
    def start(self, cwd):
        with socket() as db, socket() as web:
            db.bind((HOST, 0))
            web.bind((HOST, 0))
            self.port, http = db.getsockname()[1], web.getsockname()[1]
        self.url = f"http://{HOST}:{http}"
        self.proc = subprocess.Popen([
            "java", "-Xmx384m", "-jar", str(JAR),
            "--dashboard", "--diagnostics", "--port", str(self.port),
            "--http", str(http)
        ], cwd=cwd, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
        for line in self.proc.stdout:
            code = re.search(r"Studio code:\s*(\S+)", line)
            if code:
                self.code = code.group(1)
                break
            print(line.rstrip())
        else:
            raise RuntimeError("No startup code")
        for _ in range(50):
            try:
                with self.connect(), create_connection((HOST, http), 2):
                    assert self.proc.poll() is None
                    return
            except ConnectionError:
                time.sleep(.1)
        raise RuntimeError("Startup timed out")

    def connect(self):
        sock = create_connection((HOST, self.port), 5)
        sock.setsockopt(IPPROTO_TCP, TCP_NODELAY, 1)
        return sock

    def seed(self, commands):
        with self.connect() as sock, sock.makefile('rb') as stream:
            sock.sendall(b''.join(frame(*cmd) for cmd in commands))
            for _ in commands:
                response = stream.readline()
                assert response == b"+OK\r\n", response

    def login(self, page):
        page.goto(self.url)
        page.get_by_label("Startup code").fill(self.code)
        page.get_by_role("button", name="Connect", exact=True).click()
        page.get_by_label("Search keys").wait_for()


@contextmanager
def fixture():
    server = Server()
    with TemporaryDirectory() as tmp, sync_playwright() as pw:
        try:
            server.start(tmp)
            browser = pw.chromium.launch(executable_path=os.getenv("CHROMIUM"),
                                         args=["--disable-gpu"])
            print("Chromium", browser.version)
            try:
                yield server, browser
            finally:
                browser.close()
        finally:
            if hasattr(server, 'proc'):
                server.proc.terminate()
                try:
                    server.proc.wait(timeout=8)
                except subprocess.TimeoutExpired:
                    server.proc.kill()
                    server.proc.wait()
