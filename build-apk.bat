@echo off
setlocal EnableExtensions
where java >nul 2>nul
if errorlevel 1 (
  echo [ERROR] Java/JDK not found in PATH. Install JDK 17+ and set JAVA_HOME.
  exit /b 1
)
cd /d "%~dp0"
call gradlew.bat :app:assembleRelease -x lintVitalAnalyzeRelease -x lintVitalRelease
if errorlevel 1 exit /b %errorlevel%
echo APK: app\build\outputs\apk\release\com.serifpersia.droidtablet.apk
