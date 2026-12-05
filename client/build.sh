#!/usr/bin/env sh
set -eu

MODE="${1:-release}"
command -v go >/dev/null 2>&1 || { echo "Go not found. Install Go: https://go.dev/dl/"; exit 1; }

cd "$(dirname "$0")"
export CGO_ENABLED=0

if [ "$MODE" = "debug" ]; then
  go build -trimpath -o dist/droidtablet-pc-debug .
  echo "Built dist/droidtablet-pc-debug"
  exit 0
fi

GOOS=windows GOARCH=amd64 go build -trimpath -ldflags "-H=windowsgui -s -w" -o dist/droidtablet-pc-windows64.exe .
GOOS=linux GOARCH=amd64 go build -trimpath -ldflags "-s -w" -o dist/droidtablet-pc-linux-amd64 .
echo "Built dist/droidtablet-pc-windows64.exe and dist/droidtablet-pc-linux-amd64"
