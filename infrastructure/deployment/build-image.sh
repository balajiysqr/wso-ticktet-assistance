#!/usr/bin/env sh
set -eu
if [ "$#" -ne 1 ]; then
  printf 'Usage: %s <image-tag>\n' "$0" >&2
  exit 2
fi
cd "$(dirname "$0")/../.."
docker build -f backend/Dockerfile -t "$1" .
