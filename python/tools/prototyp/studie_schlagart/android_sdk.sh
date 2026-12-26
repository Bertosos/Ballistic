set -e
mkdir -p $BALLISTIC_DATEN/sdk
cd $BALLISTIC_DATEN/sdk
U=$(curl -sSf https://dl.google.com/android/repository/repository2-3.xml | grep -o 'commandlinetools-linux-[0-9]*_latest.zip' | sort -u | tail -1)
curl -sSf -o t.zip https://dl.google.com/android/repository/$U && unzip -qo t.zip && rm t.zip && mkdir -p cmdline-tools/latest && mv cmdline-tools/bin cmdline-tools/lib cmdline-tools/latest/ 2>/dev/null || true
yes | cmdline-tools/latest/bin/sdkmanager --sdk_root=$BALLISTIC_DATEN/sdk --licenses >/dev/null 2>&1 || true
cmdline-tools/latest/bin/sdkmanager --sdk_root=$BALLISTIC_DATEN/sdk "platforms;android-35" "build-tools;34.0.0" "platform-tools" "ndk;27.2.12479018" > sdk.log 2>&1
echo fertig
