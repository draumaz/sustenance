#!/usr/bin/env bash
# Headless Arch Linux x86_64 Android setup. Run as your regular login user.
set -euo pipefail

usage() {
    cat <<'HELP'
Usage: ./setup-android-arch.sh [--check | --install APK [SERIAL] | --help]

With no arguments, install packages with yay or pacman, set up the Android SDK,
and configure the current user's shell and USB access. Run on an up-to-date
Arch system. Review the pacman transaction and Google's SDK license prompts.
Set ANDROID_HOME before running to choose a location other than ~/Android/Sdk.

--check                   Verify the SDK, Java and ADB. List connected devices.
--install APK [SERIAL]    Update one device, keeping its app data. If several
                          devices are attached, specify the adb devices ID.
HELP
}

die() { printf 'Error: %s\n' "$*" >&2; exit 1; }
case ${1:-} in
    -h|--help) usage; exit 0 ;;
    --check) (( $# == 1 )) || die 'Run with --help for usage.' ;;
    --install) (( $# == 2 || $# == 3 )) || die 'Expected --install APK [SERIAL].' ;;
    '') ;;
    *) usage >&2; exit 2 ;;
esac
(( EUID != 0 )) || die 'Run as your normal user. The installer calls sudo when needed.'

sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-"$HOME/Android/Sdk"}}
platform=android-37.2
# AGP selects 36.0.0 for :app and :wear. Release automation also pins 37.0.0.
gradle_tools=36.0.0
build_tools=37.0.0
manager="$sdk/cmdline-tools/latest/bin/sdkmanager"
cli="$sdk/cmdline-tools/latest/bin/android"
adb="$sdk/platform-tools/adb"
jdk=/usr/lib/jvm/java-21-openjdk

if [[ ${1:-} == --install ]]; then
    [[ -f $2 && -r $2 ]] || die "Cannot read $2"
    [[ -x $adb ]] || adb=$(command -v adb) || die 'Run setup first.'
    serial=${3:-}
    if [[ -z $serial ]]; then
        devices=$("$adb" devices)
        mapfile -t ids < <(awk 'NR > 1 && NF >= 2 {print $1}' <<<"$devices")
        if (( ${#ids[@]} != 1 )); then
            printf '%s\n' "$devices" >&2
            die 'Connect one device or pass its serial after the APK.'
        fi
        serial=${ids[0]}
    fi
    [[ $("$adb" -s "$serial" get-state) == device ]] || die "Unlock and authorize $serial first."
    exec "$adb" -s "$serial" install -r "$(realpath -- "$2")"
fi

[[ -f /etc/arch-release && $(uname -m) == x86_64 ]] || die 'Requires x86_64 Arch Linux.'
[[ $sdk == /* && $sdk != *:* && $sdk != *$'\n'* ]] || die 'Select an absolute SDK path without a colon or newline.'
export ANDROID_HOME="$sdk" JAVA_HOME="$jdk"
# An inherited, conflicting SDK root confuses older Android build tooling.
unset ANDROID_SDK_ROOT
export PATH="$jdk/bin:$sdk/cmdline-tools/latest/bin:$sdk/platform-tools:$sdk/build-tools/$build_tools:$PATH"

verify() {
    for tool in "$sdk/build-tools/$gradle_tools/aapt2" "$jdk/bin/javac" "$manager" "$adb" "$sdk/build-tools/$build_tools/apksigner" \
                "$sdk/build-tools/$build_tools/zipalign" "$sdk/build-tools/$build_tools/aapt2"; do
        [[ -x $tool ]] || die "Missing $tool. Run setup again and check the license prompts."
    done
    [[ -f "$sdk/platforms/$platform/android.jar" ]] || die "Missing SDK platform $platform."
    "$jdk/bin/javac" -version
    if [[ -x $cli ]]; then
        "$cli" --no-metrics --version
    else
        "$manager" --sdk_root="$sdk" --version
    fi
    "$adb" version
    "$adb" devices -l
    if ! id -nG | tr ' ' '\n' | grep -Fxq adbusers; then
        echo 'For USB access, sign out and back in, then reconnect the cable.'
    fi
}
if [[ ${1:-} == --check ]]; then
    verify
    exit 0
fi

command -v sudo >/dev/null || die 'Set up sudo access first.'
# Use the project Gradle wrapper. It provisions the JetBrains daemon JDK.
# javac, keytool and jarsigner require development kits. Font support lets
# Android tests measure text without an X11 or Wayland session.
packages=(git openssh curl ca-certificates unzip zip jdk17-openjdk jdk21-openjdk
          fontconfig ttf-dejavu android-tools android-udev)
if command -v yay >/dev/null; then
    yay -S --repo --needed "${packages[@]}"
else
    sudo pacman -S --needed "${packages[@]}"
fi
user=$(id -un)
getent group adbusers >/dev/null || sudo systemd-sysusers android-udev.conf
if ! id -nG "$user" | tr ' ' '\n' | grep -Fxq adbusers; then
    sudo usermod -aG adbusers "$user"
fi
sudo udevadm control --reload-rules

mkdir -p "$sdk/cmdline-tools"
[[ -w $sdk ]] || die "Select a writable ANDROID_HOME. Do not run sdkmanager with sudo."
if [[ ! -x $manager ]]; then
    [[ ! -e "$sdk/cmdline-tools/latest" ]] || die "Incomplete tools at $sdk/cmdline-tools/latest. Move that directory aside first."
    # Google Android SDK Command-line Tools 24.0 for Linux.
    archive=commandlinetools-linux-17093898_latest.zip
    digest=c71a5ad028f8cd0ed744b0876beb0007f93d082a7ba3e215685bb2b6420da9d3
    tmp=$(mktemp -d "$sdk/cmdline-tools/.setup.XXXXXXXX")
    trap 'rm -rf -- "$tmp"' EXIT
    curl -fL --proto '=https' --proto-redir '=https' --retry 3 \
        "https://dl.google.com/android/repository/$archive" -o "$tmp/tools.zip"
    printf '%s  %s\n' "$digest" "$tmp/tools.zip" | sha256sum -c -
    unzip -q "$tmp/tools.zip" -d "$tmp"
    mv -T "$tmp/cmdline-tools" "$sdk/cmdline-tools/latest"
fi

# New command-line tools ship Android CLI. Existing SDKs may only have sdkmanager.
if [[ -x $cli ]]; then
    "$cli" --no-metrics --sdk="$sdk" sdk install "platforms/$platform" \
        "build-tools/$gradle_tools" "build-tools/$build_tools" platform-tools
else
    "$manager" --sdk_root="$sdk" --install "platforms;$platform" \
        "build-tools;$gradle_tools" "build-tools;$build_tools" platform-tools
fi
verify

# Write the environment once. Re-running updates only the generated file.
config="$HOME/.config/android-dev"
mkdir -p "$config"
{
    printf 'export JAVA_HOME=%q\nexport ANDROID_HOME=%q\n' "$jdk" "$sdk"
    echo 'unset ANDROID_SDK_ROOT'
    # shellcheck disable=SC2016
    printf 'export PATH="$JAVA_HOME/bin:$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/build-tools/%s:$PATH"\n' "$build_tools"
} > "$config/env.sh"
case ${SHELL:-} in
    */bash|bash) rc="$HOME/.bashrc" ;;
    */zsh|zsh) rc="${ZDOTDIR:-$HOME}/.zshrc" ;;
    *) rc='' ;;
esac
if [[ -n $rc ]]; then
    # shellcheck disable=SC2016
    line='. "$HOME/.config/android-dev/env.sh"'
    grep -Fqx "$line" "$rc" 2>/dev/null || printf '\n%s\n' "$line" >> "$rc"
    echo "Open a new terminal or run $line"
else
    echo "For Bash or Zsh, source $config/env.sh. For other shells, set the same variables in your shell configuration."
fi

cat <<'HELP'

In an SSH session or automated job, load the environment explicitly:
  . "$HOME/.config/android-dev/env.sh"

From an Android project, use its ./gradlew wrapper. For Sustenance:
  ./gradlew :app:assembleDebug :wear:assembleDebug
  adb devices -l
  adb -s PHONE_SERIAL install -r app/build/outputs/apk/debug/app-debug.apk
  adb -s WATCH_SERIAL install -r wear/build/outputs/apk/debug/wear-debug.apk

For USB, enable USB debugging on the device and accept its authorization prompt.
For wireless debugging, use the two addresses shown by the device:
  adb pair IP:PAIRING_PORT
  adb connect IP:DEBUG_PORT

To update an existing install, use its original signing key. Keep keys and
keystore.properties private. Phone and watch builds must share the same key.
HELP
