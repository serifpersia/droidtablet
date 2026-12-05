<p align="center">
  <img src="docs/repo-logo.png" alt="DroidTablet" width="320" />
</p>

# droidTablet

Android tablet/pen input for PC, made for osu! and low-latency cursor control.

## Modes
- **USB HID (best, rooted):** phone becomes a USB absolute-pointer gadget over a USB cable. No PC app needed.
- **UDP over USB tethering (good, no root):** USB cable + phone tethering, run the PC client.
- **UDP over Wi-Fi/LAN (wireless):** works when network is stable.
- **S Pen mode (TBD):** planned.

## Downloads
Get prebuilt binaries from [GitHub Releases](https://github.com/serifpersia/droidtablet/releases):
- Android: `com.serifpersia.droidtablet.apk`
- Windows: `droidtablet-pc-windows64.exe`
- Linux: `droidtablet-pc-linux-amd64`

## Build requirements
- Android APK: JDK 17+ (`java` in PATH / `JAVA_HOME` set), Android SDK, Gradle wrapper (included).
- PC client: Go 1.25+ (`go` in PATH).

## Android app (`app/`)
- Default mode is UDP. Switch to USB HID for rooted gadget mode.
- UDP: enter PC IP/port or tap an auto-discovered server, then Open Pad.
- Pad maps touch area to absolute cursor position (area % adjustable).

Build:
```bat
build-apk.bat
```
```sh
./build-apk.sh
```
Output: `app/build/outputs/apk/release/com.serifpersia.droidtablet.apk`

## PC client (`client/`)
Small Go/Ebiten UDP receiver + cursor injector (Windows SendInput, Linux uinput). Broadcasts `DROIDTABLET` beacon on UDP `:33334` for phone auto-discovery.

Build:
```bat
cd client
build.bat            :: release -> dist\droidtablet-pc-windows64.exe + dist\droidtablet-pc-linux-amd64
build.bat debug      :: debug   -> dist\droidtablet-pc-debug.exe
```
```sh
cd client
./build.sh           # release -> dist/droidtablet-pc-windows64.exe + dist/droidtablet-pc-linux-amd64
./build.sh debug     # debug   -> dist/droidtablet-pc-debug
```

Run: start client, press Start, connect phone in UDP mode (USB tethering tip: use PC `192.168.42.x` IP).

## License

Distributed under the terms of the [MIT License](LICENSE).
