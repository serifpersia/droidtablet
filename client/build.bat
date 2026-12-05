@echo off
setlocal EnableExtensions

set "MODE=%~1"
if "%MODE%"=="" set "MODE=release"

where go >nul 2>nul
if errorlevel 1 (
  echo [ERROR] Go not found in PATH.
  echo Install Go: https://go.dev/dl/
  exit /b 1
)

cd /d "%~dp0"
set "CGO_ENABLED=0"

if /I "%MODE%"=="debug" (
  go build -trimpath -o dist\droidtablet-pc-debug.exe .
  echo Built dist\droidtablet-pc-debug.exe
  exit /b %errorlevel%
)

go build -trimpath -ldflags "-H=windowsgui -s -w" -o dist\droidtablet-pc-windows64.exe .
if errorlevel 1 exit /b %errorlevel%
set "GOOS=linux"
set "GOARCH=amd64"
go build -trimpath -ldflags "-s -w" -o dist\droidtablet-pc-linux-amd64 .
if errorlevel 1 exit /b %errorlevel%
echo Built dist\droidtablet-pc-windows64.exe and dist\droidtablet-pc-linux-amd64
