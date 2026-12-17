#!/bin/sh
set -eu
cd "$(dirname "$0")"
exec java -Xms24m -Xmx192m -jar dist/omcache-server.jar start --memory 32 --clients 48 "$@"
