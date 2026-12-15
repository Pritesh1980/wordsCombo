# Build stage: compiles and tests the jar inside Docker, so the image can never pick up a stale
# jar left in target/ from an older build.
FROM maven:3-eclipse-temurin-21 AS build
WORKDIR /build
# Dependencies first, in a layer of their own that only rebuilds when pom.xml changes. CI keeps the
# layers between runs, so most builds skip the downloads from Maven Central.
COPY pom.xml .
RUN mvn -B dependency:go-offline
COPY src src
# The unit tests read the repo's dictionary.
COPY words words
RUN mvn -B package

# Runtime stage: JRE only. Named so CI's weekly rebuild can skip the cache for this stage alone.
FROM eclipse-temurin:21-jre-alpine AS runtime

# The source label links the image published to ghcr.io to this repo (its package page, and the
# permissions CI's token gets to push it). CI adds org.opencontainers.image.revision. The licenses label
# is the SPDX id of the repo's LICENSE; the JRE and Alpine packages in the image keep their own.
LABEL org.opencontainers.image.source="https://github.com/Pritesh1980/wordsCombo" \
      org.opencontainers.image.description="WordsCombo: 6-letter words to 6-digit number patterns and back" \
      org.opencontainers.image.licenses="Apache-2.0"

# The base image can trail Alpine's security fixes by weeks (OpenSSL, zlib, busybox), so take them here.
# Before the COPYs, so a code change reuses this layer; CI's weekly rebuild refreshes it.
# Then an unprivileged user; the numeric ID lets Kubernetes enforce runAsNonRoot.
RUN apk upgrade --no-cache && adduser -D -H -u 10001 combo

# Number lookups read this file (the combo.dictionary property defaults to it).
COPY words /usr/share/dict/words
COPY --from=build /build/target/wordsCombo-1.0-SNAPSHOT.jar /app/combo.jar

USER 10001

# 8080: the API and the probes (/livez, /readyz). 8081: Actuator, for Prometheus (/actuator/prometheus).
EXPOSE 8080 8081

# Exec form, so java is PID 1 and gets SIGTERM directly when the container stops. Under a memory limit
# the JVM would cap its heap at a quarter of it; 70% leaves room for the ~115 MiB it uses outside the heap.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=70", "-jar", "/app/combo.jar"]
