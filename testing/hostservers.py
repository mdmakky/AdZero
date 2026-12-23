#!/usr/bin/env python3
"""Servers on the development machine for the firewall device tests.

The Android emulator reaches this machine at 10.0.2.2 (IPv4) and fec0::2 (IPv6).
  HTTP  [::]:8099  serves 64m.bin (64 MiB of random bytes) and creative.bin (1 MiB, deterministic) from a temp directory
  UDP   [::]:8098  echoes every datagram back
  HTTP  [::]:8096  answers any path with one connection that trickles for 10 s
Run: python3 testing/hostservers.py   (Ctrl-C stops all)
"""
import http.server, os, socket, tempfile, threading, time

root = os.path.join(tempfile.gettempdir(), "adzero-testing")
os.makedirs(root, exist_ok=True)
blob = os.path.join(root, "64m.bin")
if not os.path.exists(blob) or os.path.getsize(blob) != 64 << 20:
    with open(blob, "wb") as f:
        f.write(os.urandom(64 << 20))
with open(os.path.join(root, "creative.bin"), "wb") as f:
    f.write(bytes(range(256)) * 4096)  # the probe's adsdk op fetches this as its ad creative


def udp_echo():
    s = socket.socket(socket.AF_INET6, socket.SOCK_DGRAM)
    s.setsockopt(socket.IPPROTO_IPV6, socket.IPV6_V6ONLY, 0)  # IPv4 too
    s.bind(("::", 8098))
    while True:
        data, addr = s.recvfrom(65535)
        try:
            s.sendto(data, addr)
        except OSError as e:  # macOS caps datagrams at net.inet.udp.maxdgram (9216 by default)
            print("echo failed:", len(data), e, flush=True)


class Server(http.server.ThreadingHTTPServer):
    address_family = socket.AF_INET6

    def server_bind(self):
        self.socket.setsockopt(socket.IPPROTO_IPV6, socket.IPV6_V6ONLY, 0)
        super().server_bind()


class Quiet(http.server.SimpleHTTPRequestHandler):
    def __init__(self, *a, **k):
        super().__init__(*a, directory=root, **k)

    def log_message(self, *a):
        pass


class Trickle(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        self.send_response(200)
        self.send_header("Content-Length", "100000")
        self.end_headers()
        try:
            for _ in range(100):
                self.wfile.write(bytes(1000))
                time.sleep(0.1)
        except OSError:
            pass  # the phone closed or reset the connection

    def log_message(self, *a):
        pass


threading.Thread(target=udp_echo, daemon=True).start()
threading.Thread(target=Server(("::", 8096), Trickle).serve_forever, daemon=True).start()
print("HTTP :8099 and :8096 and UDP echo :8098 on all addresses; serving", root, flush=True)
Server(("::", 8099), Quiet).serve_forever()
