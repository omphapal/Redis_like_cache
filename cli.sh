#!/bin/sh
set -eu
cd "$(dirname "$0")"
exec java -Xmx96m -jar dist/omcache-cli.jar "$@"
