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

# Runtime stage: JRE only.
FROM eclipse-temurin:21-jre-alpine

# The source label links the image published to ghcr.io to this repo (its package page, and the
# permissions CI's token gets to push it). CI adds org.opencontainers.image.revision.
LABEL org.opencontainers.image.source="https://github.com/Pritesh1980/wordsCombo" \
      org.opencontainers.image.description="WordsCombo: 6-letter words to 6-digit number patterns and back"

# Number lookups read this file (the combo.dictionary property defaults to it).
COPY words /usr/share/dict/words
COPY --from=build /build/target/wordsCombo-1.0-SNAPSHOT.jar /app/combo.jar

# Run as an unprivileged user. The numeric ID lets Kubernetes enforce runAsNonRoot.
RUN adduser -D -H -u 10001 combo
USER 10001

# 8080: the API and the probes (/livez, /readyz). 8081: Actuator, for Prometheus (/actuator/prometheus).
EXPOSE 8080 8081

# Exec form, so java is PID 1 and gets SIGTERM directly when the container stops.
ENTRYPOINT ["java", "-jar", "/app/combo.jar"]
