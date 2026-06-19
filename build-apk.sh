#!/bin/bash
# ═══════════════════════════════════════════════════════════════
#  RideBot APK Builder
#  Run inside the ridebot-web/ folder
#  Prerequisites: Node.js 18+, Java 17+, Android Studio
# ═══════════════════════════════════════════════════════════════

set -e

RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
BLUE='\033[0;34m'
NC='\033[0m'

echo -e "${BLUE}━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━${NC}"
echo -e "${BLUE}   🛵 RideBot APK Builder                   ${NC}"
echo -e "${BLUE}━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━${NC}"

echo -e "\n${YELLOW}[1/7] Checking prerequisites...${NC}"

if ! command -v node &> /dev/null; then
    echo -e "${RED}✗ Node.js not found. Install from https://nodejs.org${NC}"
    exit 1
fi
echo -e "${GREEN}✓ Node.js $(node -v)${NC}"

if ! command -v java &> /dev/null; then
    echo -e "${RED}✗ Java not found. Install JDK 17 from https://adoptium.net${NC}"
    exit 1
fi
echo -e "${GREEN}✓ Java $(java -version 2>&1 | head -1)${NC}"

if [ -z "$ANDROID_HOME" ] && [ -z "$ANDROID_SDK_ROOT" ]; then
    echo -e "${YELLOW}⚠ ANDROID_HOME not set. Trying default locations...${NC}"
    if [ -d "$HOME/Android/Sdk" ]; then
        export ANDROID_HOME="$HOME/Android/Sdk"
    elif [ -d "$HOME/Library/Android/sdk" ]; then
        export ANDROID_HOME="$HOME/Library/Android/sdk"
    elif [ -d "/usr/local/lib/android/sdk" ]; then
        export ANDROID_HOME="/usr/local/lib/android/sdk"
    else
        echo -e "${RED}✗ Android SDK not found.${NC}"
        echo "  Install Android Studio: https://developer.android.com/studio"
        echo "  Then: export ANDROID_HOME=\$HOME/Android/Sdk"
        exit 1
    fi
fi
echo -e "${GREEN}✓ Android SDK at $ANDROID_HOME${NC}"

echo -e "\n${YELLOW}[2/7] Installing npm packages...${NC}"
npm install
echo -e "${GREEN}✓ npm packages installed${NC}"

echo -e "\n${YELLOW}[3/7] Building React app (Vite)...${NC}"
npm run build
echo -e "${GREEN}✓ Web app built → dist/${NC}"

echo -e "\n${YELLOW}[4/7] Syncing Capacitor...${NC}"
npx cap sync android
echo -e "${GREEN}✓ Assets synced${NC}"

echo -e "\n${YELLOW}[5/7] Creating local.properties...${NC}"
echo "sdk.dir=$ANDROID_HOME" > android/local.properties
echo -e "${GREEN}✓ local.properties created${NC}"

echo -e "\n${YELLOW}[6/7] Ensuring Gradle wrapper jar is present...${NC}"
WRAPPER_JAR="android/gradle/wrapper/gradle-wrapper.jar"
if [ ! -f "$WRAPPER_JAR" ]; then
    echo "   Wrapper jar missing — bootstrapping via locally installed Gradle..."
    if command -v gradle &> /dev/null; then
        (cd android && gradle wrapper --gradle-version 8.4)
        echo -e "${GREEN}✓ Wrapper jar generated${NC}"
    else
        echo -e "${YELLOW}⚠ No system 'gradle' found. Opening this project once in${NC}"
        echo -e "${YELLOW}  Android Studio will auto-download the wrapper jar.${NC}"
        echo -e "${YELLOW}  Alternatively install Gradle: https://gradle.org/install${NC}"
    fi
else
    echo -e "${GREEN}✓ Wrapper jar already present${NC}"
fi

echo -e "\n${YELLOW}[7/7] Building debug APK with Gradle...${NC}"
cd android
chmod +x gradlew
./gradlew assembleDebug --no-daemon --stacktrace

echo -e "\n${GREEN}━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━${NC}"
echo -e "${GREEN}   ✅ BUILD SUCCESSFUL!                      ${NC}"
echo -e "${GREEN}━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━${NC}"

APK_PATH="app/build/outputs/apk/debug/app-debug.apk"
if [ -f "$APK_PATH" ]; then
    SIZE=$(du -sh "$APK_PATH" | cut -f1)
    echo -e "\n${GREEN}📦 APK Location:${NC}"
    echo -e "   $(pwd)/${APK_PATH}"
    echo -e "   Size: ${SIZE}"
    echo -e "\n${BLUE}📲 Install on your phone:${NC}"
    echo -e "   adb install ${APK_PATH}"
else
    echo -e "${RED}APK not found. Check Gradle output above.${NC}"
    exit 1
fi

echo -e "\n${YELLOW}💡 Tips:${NC}"
echo -e "   • Enable 'Install from unknown sources' on your phone"
echo -e "   • For release APK: ./gradlew assembleRelease (requires signing)"
echo -e "   • Open in Android Studio: npx cap open android"
