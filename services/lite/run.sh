#!/bin/sh
# Starts JobRadar lite with JVM settings sized for a 512 MB host.
#   LITE_TRAIN=1   start everything once, record the class-data archive and exit (image build only)
#   LITE_HEAP      heap, 180m by default; the rest of 512 MB goes to class metadata, threads and
#                  native buffers, measured at about 470 MB in total under load
#   LITE_YOUNG     the heap's short-lived part, 24m by default. The ten services keep about 115-130 MB
#                  alive for good; with the JVM's default split the long-lived part was only 120 MB, so
#                  it was full from the start and every few requests stopped the JVM for a full
#                  clean-up (77 of them while starting, measured locally), long enough on a tenth of a
#                  CPU to miss Render's 5-second health check. 24m leaves the long-lived part ~156 MB.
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
  "-Xmx${LITE_HEAP:-180m}" "-Xms${LITE_HEAP:-180m}" "-Xmn${LITE_YOUNG:-24m}" \
  -XX:+UseSerialGC -XX:MinHeapFreeRatio=10 -XX:MaxHeapFreeRatio=25 \
  -XX:TieredStopAtLevel=1 -XX:CICompilerCount=1 -Xss256k \
  -XX:TrimNativeHeapInterval=10000 \
  -XX:MaxMetaspaceSize=192m -XX:ReservedCodeCacheSize=48m -XX:MaxDirectMemorySize=32m \
  -XX:+ExitOnOutOfMemoryError -Duser.timezone=UTC \
  ${JAVA_OPTS:-} \
  -jar /app/jobradar-lite.jar
