<<<<<<< HEAD
# OmCache Studio 0.1.0

A local Java 25 database with a binary RESP2 listener, CLI, embedded API and optional read-only Studio. This is a single-node developer release. Keep important data elsewhere while evaluating it. [Compatibility](COMPATIBILITY.md) describes the tested subset. [Progress](PROGRESS.md) maps it to the specification.

![Live key inspector](docs/screenshots/inspector-light-1366.png)

## Windows 11 quick start

Extract the runtime ZIP to a writable folder. Open CMD inside the folder containing the launchers. The runtime includes Studio and needs Java 25. No Node, Redis or Maven process is needed.

```cmd
java -version
run-dashboard.cmd
```

Leave that terminal open. Visit [Studio](http://127.0.0.1:8090/) and enter the one-time code from the terminal. Use this exact address. One browser session can claim the code. If its cookie is lost, restart the server. The default launch is volatile. To keep data across restarts, start with `run-dashboard.cmd --data data --aof` instead.

Open a second CMD in the same folder.

```cmd
cli.cmd
```

Paste these lines into the CLI. Use Explorer to search for `demo:`, select the key and choose Hex. Leave the inspector open to see the cause after expiry.

```text
PING
SET demo:om:profile "Omkar Phapal" PX 30000
GET demo:om:profile
PTTL demo:om:profile
TYPE demo:om:profile
SCAN 0 MATCH demo:* COUNT 50
```

One isolated CLI run returned the following replies in order. Time remaining varies. Continue SCAN with the returned cursor until it is 0.

```text
PONG
OK
"Omkar Phapal"
(integer) 29997
string
["0", ["demo:om:profile"]]
```

After 32 seconds, `GET demo:om:profile` returned `(nil)` and `PTTL demo:om:profile` returned `(integer) -2`. The replacement check from the same run follows. The final two reads came one second after the writes.

```text
SET demo:other first PX 200
OK
SET demo:other replacement
OK
GET demo:other
"replacement"
PTTL demo:other
(integer) -1
```

Type `:quit` to close the CLI. Run `stop.cmd` from the same directory to stop a launcher-managed server. Ctrl+C in the server terminal also works. For a custom port use `stop.cmd 16380`. If you started a JAR directly without the launcher, use Ctrl+C. Use SAVE first when relying on manual snapshots.

## Build and test from source

Use JDK 25 with javac on PATH, Node 24 and npm. The first build downloads frontend dependencies and Maven artifacts. Open the extracted source folder in VS Code.

```cmd
java -version
javac -version
node --version
build.cmd
test.cmd
run-dashboard.cmd
```

The scripts run Maven verification, type checking, ESLint and a Vite production build. The build assembles three JARs in dist. Run the Java reactor independently with `mvnw.cmd verify`. Optional Spring Boot tests need a local Maven install of the reactor.

```cmd
mvnw.cmd -B install
mvnw.cmd -B -f omcache-spring-boot-starter\pom.xml verify
python tests\release.py
python -m pip install playwright
python -m playwright install chromium
python tests\demo.py
python tests\browser.py
```

Python is only for these additional checks. All three scripts create disposable servers. [Browser verification](docs/browser.md) includes axe and load instructions.

## Linux

```sh
./build.sh                 # source package only
./test.sh                  # source package only
./run-dashboard.sh
# In another terminal
./cli.sh PING
./cli.sh SET hello world PX 30000
./stop.sh
```

If extraction dropped executable permissions, run `chmod +x mvnw *.sh` in the source folder or `chmod +x *.sh` in the runtime folder.

## Developer tools

| Task | Windows CMD |
| --- | --- |
| Headless server | `run.cmd` |
| 32 MiB dataset target | `run-low-memory.cmd --dashboard --diagnostics` |
| Combined JAR | `java -Xmx384m -jar dist\omcache-server.jar --dashboard --diagnostics` |
| CLI using the same JAR | `java -jar dist\omcache-server.jar cli` |
| Inspect storage metadata | `cli.cmd OM.EXPLAIN hello` |
| Isolated mixed benchmark | `benchmark.cmd 10000 2 8` |
| Check against dist/SHA256SUMS | `certutil -hashfile dist\omcache-server.jar SHA256` |

Studio opens in Explorer. Slash focuses search. Choose Prefix for literal names or Glob for patterns. Filters apply during the bounded scan. Follow Next even when a filtered page has zero matches. Ctrl+K opens actions and Escape restores focus. Overview graphs real samples. Insights shows storage, CPU and socket counters, latency, slow commands and recommendations. Use the CLI for writes.

- [Commands](COMMANDS.md) · [Configuration](CONFIGURATION.md) · [Recovery](RECOVERY.md) · [Security](SECURITY.md)
- [Java APIs and Spring](SDK.md) · [Studio API](docs/API.md) · [Architecture](ARCHITECTURE.md)
- [Benchmarks](BENCHMARKS.md) · [Test report](docs/verification.md) · [Research notes](docs/research.md)

For an isolated container after building from source, run `docker compose up --build` then `docker compose exec cache java -jar omcache-cli.jar PING`. It uses container loopback only. There are no host port mappings. Use the native launchers for the browser. Container execution has not been verified here.

To repackage a verified source tree, run `python scripts/package_release.py` after the build and review the resulting archives in release. The repository owner has not selected a license for OmCache. Third-party notices are in the Studio assets.
=======
# Redis_like_cache
>>>>>>> 27b2e2138c96aed3bf898aec9d4b1dad6e0c61ae
