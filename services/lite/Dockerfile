# JobRadar lite: all ten Spring Boot services and the gateway in one JVM, for a free 512 MB host
# (Render) and for the scheduled refresh job (GitHub Actions). See docs/v2/21-free-split-deploy.md.
#
# Build after `./mvnw -pl services/lite -am package -DskipTests`, which leaves target/jobradar-lite.jar
# and target/lib/. CI then starts this image once with LITE_TRAIN=1 against a scratch Postgres to
# record a class-data archive (CDS) and commits the result; without the archive the image still runs,
# only slower and about 50 MB heavier.
FROM eclipse-temurin:21-jre

LABEL org.opencontainers.image.source="https://github.com/Seif242004/JobRadar" \
      org.opencontainers.image.description="JobRadar lite: the whole backend in one process" \
      org.opencontainers.image.licenses="MIT"

RUN groupadd --system --gid 10001 jobradar \
 && useradd --system --uid 10001 --gid jobradar --home-dir /app --no-create-home jobradar

WORKDIR /app
COPY --chown=jobradar:jobradar target/lib/ /app/lib/
COPY --chown=jobradar:jobradar target/jobradar-lite.jar /app/jobradar-lite.jar
COPY --chown=jobradar:jobradar run.sh /app/run.sh
RUN chmod 0555 /app/run.sh && chown jobradar:jobradar /app

# glibc's per-thread malloc arenas cost tens of MB that a 512 MB host can't spare.
ENV MALLOC_ARENA_MAX=2 \
    PORT=8080
USER 10001
EXPOSE 8080
ENTRYPOINT ["/app/run.sh"]
