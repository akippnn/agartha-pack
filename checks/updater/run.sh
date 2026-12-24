#!/bin/sh
# Compiles the update at the start of the game and runs its checks. They need no display and no network.
# Usage: run.sh WORK_FOLDER. Ends with 3 if gson and slf4j are not in the Gradle cache yet.
set -e
cd "$(dirname "$0")/../.."
JAVA_BIN="${JAVA_HOME:+$JAVA_HOME/bin/}"
find_jar() { find "${GRADLE_USER_HOME:-$HOME/.gradle}/caches" -name "$1" ! -name '*sources*' 2>/dev/null | tail -1; }
gson="$(find_jar 'gson-2*.jar')"
slf4j="$(find_jar 'slf4j-api-2*.jar')"
if [ -z "$gson" ] || [ -z "$slf4j" ]; then
	echo "gson and slf4j are not in the Gradle cache; build once first" >&2
	exit 3
fi
libs="$gson:$slf4j"
rm -rf "$1"
mkdir -p "$1/c" "$1/root" "$1/res"
C=common/src/xyz/agartha/helper
"${JAVA_BIN}javac" -d "$1/c" -cp "$libs" $C/PackList.java $C/ModList.java $C/Updater.java $C/EarlyUpdate.java $C/Settings.java $C/AgarthaUpdate.java $C/ModSwitch.java $C/Download.java $C/Update[UTW]*.java checks/updater/src/xyz/agartha/helper/*.java
"${JAVA_BIN}java" -cp "$1/c:$1/res:common/resources:$libs" xyz.agartha.helper.UpdaterCheck "$1/root" "$1/c" "$1/res"
