# ADR 0014: Java 21 as the baseline

- **Status:** Accepted
- **Date:** 2026-12-15

## Context

v1 used Java 25 (the current LTS at the time) with Spring Boot 4.1. v2 is built and deployed on
infrastructure the owner does not control: the build environment used for development, free CI
images, and free hosting images. Java 21 is the LTS available on all of them; Java 25 is not yet
available everywhere v2 must build and run.

## Decision

Target **Java 21** (`<java.version>21</java.version>`) for all Java modules, with Spring Boot 4.2.0,
Spring Cloud 2026.0.0 and Spring Modulith 2.2.0. Images use `eclipse-temurin:21-jre-alpine`. Use
Java 21 features freely (records, sealed interfaces, pattern matching for `switch`, virtual threads);
do not use APIs or language features newer than 21.

## Consequences

- Builds and runs identically on laptops, CI and the free VM; no toolchain downloads in CI.
- Virtual threads (final in 21) are available, which the services rely on for blocking I/O.
- Features finalised after 21 are not used: unnamed variables `_` and the Foreign Function & Memory API
  (22), stream gatherers (24) and later additions. v1 code that used them is rewritten when ported
  (small, mostly cosmetic changes).
- Moving to 25 later is a one-line property change plus base image; Spring Boot 4.2 supports both.
  The upgrade is planned once every target offers Java 25 images.

## Alternatives considered

| Option | Why not |
| --- | --- |
| Java 25 as in v1 | Not available on every build and hosting image v2 depends on. |
| Toolchains: compile for 21, build with 25 | Adds complexity without benefit while 21 is the runtime. |
| Java 17 | Loses virtual threads and other features in use; Spring Boot 4 requires 17 minimum, but 21 is the better LTS. |
