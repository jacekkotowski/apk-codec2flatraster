#!/bin/bash
# Builds out/radiofile.aar for use in any Android project. Needs the variables of the Recorder's env.sh (Android SDK, NDK): source it first.
set -e
cd "$(dirname "$0")"; RF=.; . ./flags.sh; O=out; rm -rf $O; mkdir -p $O/a/jni $O/c
SDK=${ANDROID_HOME:-/root/android-sdk}; NDK=${NDK:-$(ls -d $SDK/ndk/* | tail -1)}; TC=$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin; JAR=$(ls $SDK/platforms/android-*/android.jar | tail -1)
one() { mkdir -p $O/a/jni/$1; $TC/clang --target=$2 -DNDEBUG -w $RFFLAGS -fPIC -shared -fvisibility=hidden -Wl,-z,max-page-size=16384 -Wl,--no-undefined -o $O/a/jni/$1/libradiofile.so $RFSRCS -lm; $TC/llvm-strip --strip-unneeded $O/a/jni/$1/libradiofile.so; }
one arm64-v8a aarch64-linux-android28 & one armeabi-v7a armv7a-linux-androideabi28 & one x86_64 x86_64-linux-android28 & wait
for a in arm64-v8a armeabi-v7a x86_64; do [ -s $O/a/jni/$a/libradiofile.so ] || { echo "no library for $a"; exit 1; }; done
javac -encoding UTF-8 -nowarn --release 11 -cp $JAR -d $O/c src/pl/radiofile/*.java 2>&1 | grep -v "^Picked up\|^Note" || true
(cd $O/c && zip -qr ../a/classes.jar pl)
echo '<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="pl.radiofile"><uses-sdk android:minSdkVersion="28"/><uses-permission android:name="android.permission.RECORD_AUDIO"/></manifest>' > $O/a/AndroidManifest.xml
echo '-keep class pl.radiofile.Modem { native <methods>; }' > $O/a/proguard.txt; touch $O/a/R.txt; cp codec2-1.2/COPYING $O/a/LICENSE
(cd $O/a && zip -qr ../radiofile.aar .); ls -l $O/radiofile.aar; unzip -l $O/radiofile.aar | grep -c "Modem\|\.so\|classes.jar"
