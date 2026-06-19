@echo off
REM ═══════════════════════════════════════════════════════════════
REM  RideBot APK Builder — Windows
REM  Run in the ridebot-web\ folder
REM ═══════════════════════════════════════════════════════════════

echo.
echo  ======================================
echo    RideBot APK Builder (Windows)
echo  ======================================
echo.

node -v >nul 2>&1
IF %ERRORLEVEL% NEQ 0 (
    echo [ERROR] Node.js not found. Install from https://nodejs.org
    pause & exit /b 1
)
echo [OK] Node.js found

java -version >nul 2>&1
IF %ERRORLEVEL% NEQ 0 (
    echo [ERROR] Java not found. Install JDK 17 from https://adoptium.net
    pause & exit /b 1
)
echo [OK] Java found

IF "%ANDROID_HOME%"=="" (
    IF EXIST "%LOCALAPPDATA%\Android\Sdk" (
        SET ANDROID_HOME=%LOCALAPPDATA%\Android\Sdk
    ) ELSE (
        echo [ERROR] ANDROID_HOME not set and SDK not found.
        echo Install Android Studio: https://developer.android.com/studio
        pause & exit /b 1
    )
)
echo [OK] Android SDK: %ANDROID_HOME%

echo.
echo [1/6] Installing npm packages...
call npm install

echo.
echo [2/6] Building React app...
call npm run build

echo.
echo [4/6] Syncing Capacitor...
call npx cap sync android

echo.
echo [5/6] Creating local.properties...
echo sdk.dir=%ANDROID_HOME:\=/% > android\local.properties

IF NOT EXIST "android\gradle\wrapper\gradle-wrapper.jar" (
    echo.
    echo [INFO] Gradle wrapper jar missing.
    echo        Open this project once in Android Studio to auto-download it,
    echo        or install Gradle and run: gradle wrapper --gradle-version 8.4
    echo        ^(from inside the android\ folder^)
)

echo.
echo [6/6] Building APK...
cd android
call gradlew.bat assembleDebug --no-daemon

echo.
echo [6/6] Done!
echo.
echo  ======================================
echo    BUILD COMPLETE!
echo  ======================================
echo.
echo  APK: android\app\build\outputs\apk\debug\app-debug.apk
echo.
echo  Install: adb install app\build\outputs\apk\debug\app-debug.apk
echo.
pause
