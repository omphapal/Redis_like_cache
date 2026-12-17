"""Separately measure loopback GET latency and the server's sampled command p99."""
from studio_fixture import fixture, frame
import json
import random
from time import perf_counter_ns

SIZE = 100_000
VALUE = b"a" * 32
REPLY = b"$32\r\n" + VALUE + b"\r\n"


def key(index):
    return f"load:profile:{index:06d}"


def sample(server, ctx, requests, seconds=1.25):
    samples = []
    with server.connect() as sock, sock.makefile('rb') as stream:
        start = perf_counter_ns()
        while perf_counter_ns() - start < seconds * 1e9:
            for request in requests:
                before = perf_counter_ns()
                sock.sendall(request)
                assert stream.read(len(REPLY)) == REPLY
                samples.append(perf_counter_ns() - before)
        end = perf_counter_ns()
    metrics = ctx.request.get(server.url + "/api/v1/metrics").json()
    samples.sort()
    return dict(count=len(samples), ops=round(len(samples)*1e9/(end-start)),
                serverP99us=metrics["p99"],
                wireP99us=samples[int(len(samples)*.99)]/1000)


def benchmark(server, browser):
    for offset in range(0, SIZE, 128):
        server.seed([("SET", key(i), VALUE) for i in range(offset, min(offset+128, SIZE))])
    ctx = browser.new_context(viewport={"width":1366, "height":768})
    page = ctx.new_page()
    server.login(page)
    page.close()
    rng = random.Random(9401)
    requests = [frame("GET", key(rng.randrange(SIZE))) for _ in range(1024)]
    print("Warmup", sample(server, ctx, requests, 2))
    results = []
    for mode in ("closed", "open", "open", "closed", "closed", "open"):
        row = {"mode":mode}
        if mode == "open":
            page = ctx.new_page()
            sizes = []
            # Chromium can discard an aborted refresh body. Capture the declared byte
            # count directly from the first successful server response.
            page.on("response",lambda r: sizes.append(int(r.headers["content-length"]))
                    if r.ok and r.url.endswith("/scan") else None)
            before = perf_counter_ns()
            page.goto(server.url, wait_until="domcontentloaded")
            page.get_by_text("load:profile:", exact=False).first.wait_for(timeout=5000)
            row["firstRowMs"] = round((perf_counter_ns()-before)/1e6, 1)
            row["firstScanBytes"] = sizes[0]
        row.update(sample(server, ctx, requests))
        if mode == "open":
            row["domRows"] = page.locator("tbody tr").count()
            cdp = ctx.new_cdp_session(page)
            cdp.send("HeapProfiler.collectGarbage")
            row["retainedJSBytes"] = cdp.send("Runtime.getHeapUsage")["usedSize"]
            page.close()
        print(json.dumps(row), flush=True)
        results.append(row)
    ctx.close()
    return results


if __name__ == "__main__":
    with fixture() as (server, browser):
        benchmark(server, browser)
