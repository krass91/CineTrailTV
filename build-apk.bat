@echo off
setlocal
cd /d "%~dp0"

rem Gradle 9.7.1 needs JDK 21. Prefer the JDK already provisioned for this workspace.
set "JDK21=C:\Users\krasi\.gradle\jdks\eclipse_adoptium-21-amd64-windows.2"
if exist "%JDK21%\bin\java.exe" set "JAVA_HOME=%JDK21%"

if not defined JAVA_HOME (
    echo JDK 21 is required to build CineTrail TV.
    echo Set JAVA_HOME to a JDK 21 installation and run this script again.
    exit /b 1
)

call gradlew.bat assembleRelease --console=plain
if errorlevel 1 exit /b 1

if not exist "dist" mkdir "dist"
copy /Y "app\build\outputs\apk\release\app-release.apk" "dist\CineTrail-TV-2.0.0.apk" >nul
copy /Y "dist\CineTrail-TV-2.0.0.apk" "CineTrail-TV-2.0.0.apk" >nul
echo.
echo APK ready: %CD%\dist\CineTrail-TV-2.0.0.apk
endlocal
