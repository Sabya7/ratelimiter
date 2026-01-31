#!/usr/bin/env bash
set -e

JAVA_VMS="${HOME}/Library/Java/JavaVirtualMachines"


if [ -n "$JAVA_25_HOME" ]; then
  export JAVA_HOME="$JAVA_25_HOME"
elif [ -d "$JAVA_VMS" ]; then

  for dir in "$JAVA_VMS"/corretto-25* "$JAVA_VMS"/openjdk-25* "$JAVA_VMS"/*25*; do
    [ -d "$dir" ] || continue
    if [ -d "$dir/Contents/Home" ]; then
      export JAVA_HOME="$dir/Contents/Home"
      break
    elif [ -d "$dir/Home" ]; then
      export JAVA_HOME="$dir/Home"
      break
    fi
  done
fi

# Fallback: macOS system java_home
if [ -z "$JAVA_HOME" ] && command -v /usr/libexec/java_home &>/dev/null; then
  export JAVA_HOME=$(/usr/libexec/java_home -v 25 2>/dev/null || /usr/libexec/java_home -v 25.0 2>/dev/null || true)
fi

if [ -z "$JAVA_HOME" ] || [ ! -d "$JAVA_HOME" ]; then
  echo "Java 25 not found. Searched: $JAVA_VMS (folders matching *25*)"
  echo "Set JAVA_25_HOME or install JDK 25 in $JAVA_VMS"
  exit 1
fi

echo "Using JAVA_HOME=$JAVA_HOME"
"$JAVA_HOME/bin/java" -version

exec ./gradlew "$@"
