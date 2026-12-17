#!/bin/sh
set -eu
cd "$(dirname "$0")"
exec java -Xms32m -Xmx384m -jar dist/omcache-server.jar start --dashboard --diagnostics "$@"
