#!/bin/sh
# Starts JobRadar lite with JVM settings sized for a 512 MB host.
#   LITE_TRAIN=1   start everything once, record the class-data archive and exit (image build only)
#   LITE_HEAP      maximum heap, 180m by default; the rest of 512 MB goes to class metadata, threads and
#                  native buffers, measured at about 470 MB in total under load
#   JAVA_OPTS      extra JVM flags, added last
set -eu

archive=/app/jobradar-lite.jsa
if [ -n "${LITE_TRAIN:-}" ]; then
  cds="-XX:ArchiveClassesAtExit=$archive -Djobradar.lite.exit-when-up=true"
elif [ -f "$archive" ]; then
  cds="-XX:SharedArchiveFile=$archive -Xshare:auto"
else
  cds=""
fi

# shellcheck disable=SC2086 # cds and JAVA_OPTS are lists of flags
exec java $cds \
  "-Xmx${LITE_HEAP:-180m}" -Xms32m \
  -XX:+UseSerialGC -XX:MinHeapFreeRatio=10 -XX:MaxHeapFreeRatio=25 \
  -XX:TieredStopAtLevel=1 -Xss256k \
  -XX:MaxMetaspaceSize=192m -XX:ReservedCodeCacheSize=48m -XX:MaxDirectMemorySize=32m \
  -XX:+ExitOnOutOfMemoryError -Duser.timezone=UTC \
  ${JAVA_OPTS:-} \
  -jar /app/jobradar-lite.jar
