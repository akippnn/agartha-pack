#!/bin/sh
# Compiles the link to the gate and checks it against stand-in gates on this computer. Needs no network and no game.
# Usage: run.sh WORK_FOLDER. Ends with 3 if slf4j is not in the Gradle cache yet.
set -e
cd "$(dirname "$0")/../.."
JAVA_BIN="${JAVA_HOME:+$JAVA_HOME/bin/}"
slf4j="$(find "${GRADLE_USER_HOME:-$HOME/.gradle}/caches" -name 'slf4j-api-2*.jar' ! -name '*sources*' 2>/dev/null | tail -1)"
if [ -z "$slf4j" ]; then
	echo "slf4j is not in the Gradle cache; build once first" >&2
	exit 3
fi
rm -rf "$1"
mkdir -p "$1"
C=common/src/xyz/agartha/helper
"${JAVA_BIN}javac" -d "$1" -cp "$slf4j" $C/Link.java $C/Path.java $C/Route.java checks/link/src/xyz/agartha/helper/LinkCheck.java
"${JAVA_BIN}java" -Djava.net.preferIPv6Addresses=true -cp "$1:$slf4j" xyz.agartha.helper.LinkCheck
