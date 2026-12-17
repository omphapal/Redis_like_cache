#!/bin/sh
set -eu
cd "$(dirname "$0")"
exec java -Xms64m -Xmx384m -jar dist/omcache-server.jar benchmark "$@"
