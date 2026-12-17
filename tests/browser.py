"""Run on a fresh isolated executable JAR. Do not distribute private failure traces."""
import os
from pathlib import Path
import re
from tempfile import mkdtemp
import uuid
from playwright.sync_api import expect
from studio_fixture import fixture, frame

screens = Path(os.environ.get("SCREEN_DIR") or mkdtemp(prefix="omcache-check-"))
screens.mkdir(exist_ok=True, parents=True)
print("Local review directory", screens)
axe_path = os.environ.get("AXE_JS")
issues = []


def capture(page, name, audit=False):
    page.wait_for_timeout(260)
    page.screenshot(path=screens / (name + ".png"))
    if page.evaluate("document.documentElement.scrollWidth > innerWidth"):
        issues.append(f"Horizontal overflow in {name}")
    if audit and axe_path:
        results = page.evaluate("""async () => {
          let {violations} = await axe.run(document);
          return violations.map(v => [v.id, v.nodes.length,
            v.nodes.slice(0,4).map(n=>[n.target, n.failureSummary])]);
        }""")
        if results:
            print(name, results, flush=True)
            issues.append("axe " + name)


def auth_tests(ctx, server):
    base = server.url + "/api/v1/"
    headers = {"Origin": server.url}
    assert ctx.request.post(base+"session", headers=headers, data={"code":server.code}).status == 401
    assert ctx.request.post(base+"scan", headers=headers, data={}).status == 403
    headers["X-CSRF-Token"] = ctx.request.get(base+"status").json()["csrf"]
    assert ctx.request.post(base+"command", headers=headers, data={"args":["SET","denied","1"]}).status == 403
    headers["Origin"] = "http://wrong.invalid"
    assert ctx.request.post(base+"scan", headers=headers, data={}).status == 403
    print("Session replay, CSRF, permission and cross-origin checks passed", flush=True)


def exercise(page, server):
    def button(name):
        return page.get_by_role("button", name=name, exact=True)
    search = page.get_by_label("Search keys")
    inspect = page.locator("aside pre")
    expect(page.get_by_text("No keys yet", exact=True)).to_be_visible()
    expect(page.get_by_text("Live", exact=True)).to_be_visible(timeout=9000)
    capture(page, "empty", True)
    page.keyboard.press("/")
    expect(search).to_be_focused()
    page.keyboard.press("Control+k")
    expect(page.get_by_role("dialog")).to_be_visible()
    page.keyboard.press("Escape")
    expect(search).to_be_focused()
    session = "demo:session:" + uuid.uuid4().hex[:8]
    server.seed([("SET", session, "Omkar Phapal", "PX", 4500)])
    search.fill("demo:session:")
    button(session).press("Enter")
    expect(inspect).to_have_text("Omkar Phapal")
    button("Hex").click()
    expect(inspect).to_have_text("4f 6d 6b 61 72 20 50 68 61 70 61 6c")
    expect(page.locator("aside strong")).to_contain_text(re.compile("expir",re.I), timeout=8500)
    expect(button(session)).to_have_count(0)
    capture(page, "expiration")
    page.keyboard.press("Escape")
    search.fill("")
    print("Keyboard flow, byte display and observed expiration passed", flush=True)

    with server.connect() as sock:
        sock.sendall(frame("HSET","account:location","city","Pune"))
        assert sock.recv(128).startswith(b":1")
    button("account:location").click()
    expect(inspect).to_contain_text('"city" → "Pune"')
    profile = "users:1042:profile"
    raw = '<img src=x onerror="window.unsafe=1">'
    server.seed([
        ("SET", profile, '{"name":"Omkar Phapal","locale":"en-IN","plan":"developer"}'),
        ("SET", "cache:html", raw),
        ("SET", "cache:binary", b"\xff\x00\r\n"),
        ("SET", "cache:preview", b"x"*9999),
        ("SET", "jobs:queue:counter", 151),
        ("SET", "inventory:product:112", 84),
        ("SET", "orders:recent:limit", 20),
        ("SET", "sessions:active:1042", "active", "EX", 240),
        ("SET", "feature:checkout", "enabled", "EX", 40),
    ])
    button("cache:html").click()
    expect(inspect).to_have_text(raw)
    assert not page.locator("aside img").count() and not page.evaluate("window.unsafe")
    button("cache:binary").click()
    expect(inspect).to_have_text("ff 00 0d 0a")
    button("cache:preview").click()
    expect(inspect).to_have_text("x"*4096)
    button("Load more").click()
    expect(inspect).to_have_text("x"*9999)
    button(profile).click()
    button("JSON").click()
    expect(inspect).to_contain_text('"name": "Omkar Phapal"')
    print("Inert HTML, binary, preview and JSON passed", flush=True)

    button("Console").click()
    cmd = page.get_by_label("Command",exact=True)
    cmd.fill("SET denied 1")
    cmd.press("Enter")
    expect(page.get_by_role("log")).to_contain_text("Permission denied")
    cmd.press("ArrowUp")
    expect(cmd).to_have_value("")
    cmd.press("Escape")
    cdp = page.context.new_cdp_session(page)
    for dark in [False,True]:
        theme = "dark" if dark else "light"
        if dark:
            button("Dark mode").click()
        for width,height in [(1366,768),(1920,1080),(390,844),(683,384)]:
            page.set_viewport_size(dict(width=width,height=height))
            if width == 683:
                cdp.send("Emulation.setDeviceMetricsOverride",
                         dict(width=683,height=384,deviceScaleFactor=2,mobile=False))
            suffix = f"{theme}-{width}"
            audit = width == 1366
            capture(page, "inspector-"+suffix, audit)
            if width < 901:
                button("Close inspector").click()
                capture(page, "list-"+suffix, audit)
            button("Overview").click()
            page.get_by_role("heading",name="Overview").wait_for()
            capture(page, "overview-"+suffix, audit)
            button("Insights").click()
            expect(page.get_by_role("heading", name="Performance advisor")).to_be_visible()
            expect(page.get_by_text("Memory only")).to_be_visible()
            capture(page, "insights-"+suffix, audit)
            button("Explorer").click()
            button("Console").click()
            cmd = page.get_by_label("Command",exact=True)
            cmd.fill("PING")
            cmd.press("Enter")
            expect(page.get_by_text(re.compile("PONG")).last).to_be_visible()
            capture(page, "console-"+suffix, audit)
            page.keyboard.press("Escape")
            expect(cmd).to_be_hidden()
            if width < 901:
                button(profile).click()
                expect(inspect).to_be_visible()
        cdp.send("Emulation.clearDeviceMetricsOverride")
        page.set_viewport_size(dict(width=1366,height=768))
    print("Both themes, desktop, narrow layouts and console passed",flush=True)


def run(server, browser):
    ctx = browser.new_context(viewport={"width":1366,"height":768})
    if axe_path:
        ctx.add_init_script(path=axe_path)
    page = ctx.new_page()
    page.set_default_timeout(5000)
    page.on("pageerror",lambda err: issues.append(str(err)))
    assert ctx.request.get(server.url+"/api/v1/status").status == 401
    # Interrupt only the initial event stream. Wait for a subsequent real server response.
    page.route("**/api/v1/events", lambda r:r.abort(), times=1)
    server.login(page)
    auth_tests(ctx,server)
    ctx.tracing.start(screenshots=True, snapshots=True)
    try:
        exercise(page, server)
        assert not issues, issues
    except Exception:
        print("Problems", issues)
        page.screenshot(path=screens / "failed.png")
        ctx.tracing.stop(path=screens / "private-trace.zip")
        raise
    else:
        ctx.tracing.stop()
        print("Browser checks passed. axe enabled:", bool(axe_path))
    finally:
        ctx.close()


if __name__ == "__main__":
    with fixture() as (server,browser):
        run(server,browser)
