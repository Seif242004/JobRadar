#!/usr/bin/env bash
# Creates the JobRadar topics (platform/jobradar-contracts Topics.java, docs/v2/05-events.md) and a
# dead-letter topic for each. Idempotent: existing topics are left alone, so it runs on every
# `compose up`. Brokers in compose and on the VM have auto topic creation switched off, so a typo in a
# topic name fails loudly instead of silently creating a one-partition topic.
set -euo pipefail

BOOTSTRAP="${KAFKA_BOOTSTRAP_SERVERS:-kafka:19092}"
RF="${KAFKA_REPLICATION_FACTOR:-1}"
TOPICS_BIN=/opt/kafka/bin/kafka-topics.sh

DAY_MS=86400000
DLT_RETENTION_MS=$((14 * DAY_MS))

# topic                       partitions  retention-days  cleanup policy
# Partition counts follow the aggregates' parallelism: postings and matches are the hot path.
# jobradar.user.v1 is compacted (latest state per user) and also expires after 30 days, so a
# user.deleted tombstone-like event survives long enough for every consumer to see it.
TOPICS=(
  "jobradar.user.v1         3  30  compact,delete"
  "jobradar.profile.v1      3  7   delete"
  "jobradar.posting.v1      6  14  delete"
  "jobradar.match.v1        6  7   delete"
  "jobradar.feedback.v1     3  90  delete"
  "jobradar.cv.v1           3  7   delete"
  "jobradar.application.v1  3  30  delete"
)

echo "create-topics: waiting for ${BOOTSTRAP}"
existing=""
for _ in $(seq 1 60); do
  if existing="$("${TOPICS_BIN}" --bootstrap-server "${BOOTSTRAP}" --list 2>/dev/null)"; then break; fi
  sleep 2
done

# Each kafka-topics.sh call starts a JVM, so topics that already exist are skipped without one.
create() {
  local name=$1 partitions=$2 retention_ms=$3 policy=$4
  if grep -qx "${name}" <<<"${existing}"; then
    echo "create-topics: ${name} exists"
    return
  fi
  "${TOPICS_BIN}" --bootstrap-server "${BOOTSTRAP}" --create --if-not-exists \
    --topic "${name}" --partitions "${partitions}" --replication-factor "${RF}" \
    --config "cleanup.policy=${policy}" --config "retention.ms=${retention_ms}" >/dev/null
  echo "create-topics: ${name} (${partitions} partitions, ${policy}, retention ${retention_ms} ms)"
}

for row in "${TOPICS[@]}"; do
  read -r name partitions days policy <<<"${row}"
  create "${name}" "${partitions}" $((days * DAY_MS)) "${policy}"
  # Spring Kafka's DeadLetterPublishingRecoverer writes to the same partition number on <topic>.dlt,
  # so a DLT needs at least as many partitions as its source. DLTs are never compacted.
  create "${name}.dlt" "${partitions}" "${DLT_RETENTION_MS}" "delete"
done

echo "create-topics: done"
