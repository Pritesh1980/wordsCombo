[![Build Status](https://pritesh1980.visualstudio.com/WordsCombo/_apis/build/status/Pritesh1980.wordsCombo?branchName=master)](https://pritesh1980.visualstudio.com/WordsCombo/_build/latest?definitionId=1&branchName=master)
# wordsCombo
Word Combination Generator

This project generates 6 digit numbers from words such that A=1, B=2...J=0, K=1 etc.
Additionally, it takes a 6 digit number and works out the possible words that this could have come from.

It is a simple app, mostly used so I can test unit testing frameworks, code coverage and profiling tools as well as various CI/CD pipelines - local and on Cloud platforms.

# Spring Boot
A Spring Boot 4 application on Java 21. Build and test with `mvn verify`, run with `mvn spring-boot:run`.

Endpoints (JSON) on port 8080:
- `GET /combo`: health check. 503 if the dictionary didn't load.
- `GET /readyz` and `/livez`: Kubernetes probes. Readiness is DOWN (503) without a dictionary; liveness
  isn't, since a restart won't fix that.
- `GET /combo/words/{word}`: e.g. `localhost:8080/combo/words/random` returns `[8,1,4,4,5,3]`
- `GET /combo/numbers/{number}`: e.g. `localhost:8080/combo/numbers/814453` returns `["RANDOM","RANDEM"]`.
  Words come most common first, then alphabetically where counts tie or a word has none (see Word frequency).

Actuator has its own management port, 8081, so whatever can reach the API (such as `combo-service`) can't
read it: `/actuator/**` is 404 on 8080. Only health and prometheus are exposed (plus the `/actuator` index):
- `GET /actuator/prometheus`: metrics for Prometheus.
- `GET /actuator/health/readiness` and `/liveness`: the same probes. The root `/actuator/health` is DOWN without
  a dictionary too, so don't use it for liveness checks.

An invalid word or number returns 400 as an RFC 9457 problem detail (`application/problem+json`), e.g.
`{"detail":"Number must be exactly 6 digits","status":400,"title":"Bad Request"}`.
Other errors, such as an unknown path (404), still use Spring Boot's default error body.

Configuration:
- `combo.dictionary`: word list to load (default `/usr/share/dict/words`), e.g. `--combo.dictionary=words`
- `management.server.port`: Actuator's port (default `8081`)

Word frequency: `src/main/resources/word-frequency.txt` (in the jar) counts how often each 6-letter word in `words`
appears in English Wikipedia. It comes from `enwiki-2023-04-13.txt` in
[IlyaSemenov/wikipedia-word-frequency](https://github.com/IlyaSemenov/wikipedia-word-frequency), MIT licence,
copyright (c) 2015 Ilya Semenov; the file's header has the commit, how it was filtered and the full licence.
If it's missing or unreadable, the app logs an error and number lookups fall back to alphabetical order.

# Tests
- `mvn verify`: unit and API tests, plus JaCoCo coverage in `target/site/jacoco/`.
- `DockerImageIT` runs the real Docker image with Testcontainers (probes, dictionary, user, labels). It needs Docker
  and an image, and is skipped otherwise:
  `docker build -t combo:local . && mvn test-compile failsafe:integration-test failsafe:verify -Dcombo.image=combo:local`.
  CI runs it against the image it then publishes.
- `k8s/kind-test.sh IMAGE` deploys `k8s/` to a [kind](https://kind.sigs.k8s.io/) cluster running `IMAGE` instead of
  the published `:latest`, then checks the rollout (probes, `runAsNonRoot`), a number lookup through
  `combo-service`, that the service doesn't expose `/actuator/prometheus`, and that the pod serves it where its
  `prometheus.io/*` annotations say. It only uses the kind cluster's kubectl context, never your current one:
  `docker build -t combo:local . && kind create cluster && k8s/kind-test.sh combo:local`.
  CI runs it after `DockerImageIT`.
- `k6/load-test.js` is a [k6](https://grafana.com/docs/k6/) HTTP load test: 30 s ramping to 500 requests/s of random
  number lookups, word lookups and invalid input. It fails (exit code 99) on an unexpected status, a failed check,
  p95 over 50 ms or p99 over 200 ms, or requests k6 couldn't start on time because the server fell behind.
  With the app on port 8080: `k6 run k6/load-test.js`, or without installing k6:
  `docker run --rm -i -e BASE_URL=http://host.docker.internal:8080 grafana/k6:2.4.0 run - <k6/load-test.js`.
  CI runs it against the image last, publishing only if all three image tests pass; the numbers are in the job summary.
- `mvn test-compile org.pitest:pitest-maven:mutationCoverage`: mutation testing with PIT, a minute or two.
  It makes small changes to the code and checks some test fails for each. Report: `target/pit-reports/index.html`.
  CI runs it too: the score is in the job summary and the report is attached to the run as `pit-report`.

# Docker
The image builds the jar itself, so no `mvn package` is needed first.

Usage:
- Build: `docker build -t combo:0.0.3 .`
- Run: `docker run -p 8080:8080 combo:0.0.3` (add `-p 8081:8081` for Actuator's metrics)

CI publishes every `master` build to GitHub Container Registry, tagged `sha-<short commit>` and `latest`:
- `docker run -p 8080:8080 ghcr.io/pritesh1980/wordscombo:latest`

# Swagger
OpenAPI docs via springdoc.
- http://localhost:8080/swagger-ui.html
- http://localhost:8080/v3/api-docs

# Kubernetes
Kubernetes deployment and service configurations are in the k8s folder. The deployment runs the
published `ghcr.io/pritesh1980/wordscombo:latest`. To run a local build instead (e.g. Docker Desktop's
cluster), apply it and then `kubectl set image deployment/combo-deploy combo=combo:0.0.3`.
The probes use `/readyz` and `/livez` on the API's port. `combo-service` only exposes the API, so Prometheus
scrapes each pod's port 8081; the pod's `prometheus.io/*` annotations say where, for setups that use them.
CI deploys both files to a kind cluster before publishing an image (`k8s/kind-test.sh`, see Tests).

Usage examples:
- `kubectl get pods`
- `kubectl apply -f deployment.yml`
- `kubectl get pods`
- `kubectl get deployments`
- `kubectl describe deployment combo-deploy`
- `kubectl scale --replicas=2 deployment/combo-deploy`
- `kubectl describe deployment combo-deploy`
- `kubectl create -f service.yml`
- `kubectl get services`
- `kubectl port-forward service/combo-service 8080:80`
- `kubectl port-forward deployment/combo-deploy 8081` (Actuator, on one pod)
- `kubectl delete deployment combo-deploy`
- `kubectl delete service combo-service`