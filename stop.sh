#!/bin/sh
set -eu
cd "$(dirname "$0")"
exec java -Xmx64m -jar dist/omcache-server.jar stop "$@"
