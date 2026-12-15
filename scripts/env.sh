#!/usr/bin/env bash
# Source this file: `source scripts/env.sh`
_dumbbo_root="$(cd "$(dirname "${BASH_SOURCE[0]:-$0}")/.." && pwd)"
export JAVA_HOME="$_dumbbo_root/.sdk/jdk"
export ANDROID_HOME="$_dumbbo_root/.sdk/android-sdk"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export ANDROID_AVD_HOME="$_dumbbo_root/.sdk/avd"
export COMPILE_SDK=37
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH"
unset _dumbbo_root
