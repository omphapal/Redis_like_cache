#!/bin/sh
set -eu
cd "$(dirname "$0")"
npm --prefix studio ci --ignore-scripts
npm --prefix studio test
./mvnw -B -ntp verify
java scripts/Assemble.java
