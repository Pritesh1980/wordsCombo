[![Build Status](https://pritesh1980.visualstudio.com/WordsCombo/_apis/build/status/Pritesh1980.wordsCombo?branchName=main)](https://pritesh1980.visualstudio.com/WordsCombo/_build/latest?definitionId=1&branchName=main)
# wordsCombo
Word Combination Generator

This project generates 6 digit numbers from words such that A=1, B=2...J=0, K=1 etc.
Additionally, it takes a 6 digit number and works out the possible words that this could have come from.

It is a simple app, mostly used so I can test unit testing frameworks, code coverage and profiling tools as well as various CI/CD pipelines - local and on Cloud platforms.

# Spring Boot
A Spring Boot 4 application on Java 21. Build and test with `mvn verify`, run with `mvn spring-boot:run`.

Endpoints (JSON) on port 8080:
- `GET /`: the city, a three.js page that draws the dictionary as a night city (see The city below).
- `GET /combo`: health check. 503 if the dictionary didn't load.
- `GET /readyz` and `/livez`: Kubernetes probes. Readiness is DOWN (503) without a dictionary; liveness
  isn't, since a restart won't fix that.
- `GET /combo/words/{word}`: e.g. `localhost:8080/combo/words/random` returns `[8,1,4,4,5,3]`
- `GET /combo/numbers/{number}`: e.g. `localhost:8080/combo/numbers/814453` returns `["RANDOM","RANDEM"]`.
  Words come most common first, then alphabetically where counts tie or a word has none (see Word frequency).
- `GET /combo/numbers`: every number that has words, each with its words in the same order and their English
  Wikipedia counts (0 when the frequency list doesn't have the word), e.g.
  `{"813358":[{"word":"HAMMER","count":30839},{"word":"HUMMER","count":1094},...],...}`. 13,947 numbers, about
  651 KB, or 139 KB gzipped. Without a dictionary it's `{}`. The city page loads it. The app writes and gzips it
  once at startup, so a request costs about as much as a lookup. It has a weak `ETag` and `Cache-Control: no-cache`,
  so a browser keeps its copy and gets a 304 while the list is unchanged.

Actuator has its own management port, 8081, so whatever can reach the API (such as `combo-service`) can't
read it: `/actuator/**` is 404 on 8080. Only health, prometheus and info are exposed (plus the `/actuator` index):
- `GET /actuator/prometheus`: metrics for Prometheus.
- `GET /actuator/info`: which build this is, e.g. `{"build":{"version":"1.2.0","commit":"108d743e…",…}}`. The commit
  is the one CI built the image from (the image's `org.opencontainers.image.revision` label says the same); a local
  build says `unknown`, and anything but a release has pom.xml's snapshot version.
- `GET /actuator/health/readiness` and `/liveness`: the same probes. The root `/actuator/health` is DOWN without
  a dictionary too, so don't use it for liveness checks.

An invalid word or number returns 400 as an RFC 9457 problem detail (`application/problem+json`), e.g.
`{"detail":"Number must be exactly 6 digits","status":400,"title":"Bad Request"}`.
Other errors, such as an unknown path (404), still use Spring Boot's default error body.

Configuration:
- `combo.dictionary`: word list to load (default `/usr/share/dict/words`), e.g. `--combo.dictionary=words`
- `management.server.port`: Actuator's port (default `8081`)
- `server.compression.enabled=true` (in `application.properties`): responses of 2 KB or more are gzipped for clients
  that ask, such as the city page's files. Lookups are smaller, so they're unchanged, and `GET /combo/numbers` comes
  gzipped from the app. The management port gets the same setting, so `/actuator/prometheus` is gzipped for
  scrapers that ask
- `spring.web.resources.cache.*` (in `application.properties`): static files (the city page, three.js, Swagger UI)
  are sent with `Cache-Control: no-cache` and a weak `ETag` from their content (`StaticFiles`), so browsers revalidate
  each time and get a 304 until a file changes. There's no `Last-Modified`: the jar dates every file 1980-02-01, so a
  date can't say a file changed, and browsers used to keep the old page after a deploy. The ETag is weak because
  Tomcat won't gzip a response with a strong one

Word frequency: `src/main/resources/word-frequency.txt` (in the jar) counts how often each 6-letter word in `words`
appears in English Wikipedia. It comes from `enwiki-2023-04-13.txt` in
[IlyaSemenov/wikipedia-word-frequency](https://github.com/IlyaSemenov/wikipedia-word-frequency), MIT licence,
copyright (c) 2015 Ilya Semenov; the file's header has the commit, how it was filtered and the full licence.
If it's missing or unreadable, the app logs an error and number lookups fall back to alphabetical order.

# The city
`http://localhost:8080/` draws the dictionary as a night city. The million numbers are a 1,000 × 1,000 grid (row is
the first three digits, column the last three), and each of the 13,947 numbers with words is a building, one storey
per word. Each storey's six windows spell its word, brighter the more common it is, and each roof shows the number.
You can fly around with the mouse or touch, click or tap a building to read its words, and type a word or a number
to fly there. The rain button starts a simulated load test (400 random lookups a second, like k6), with lightning
on lookups that find three or more words; thunder has its own button.

It's plain ES modules in `src/main/resources/static/` (`index.html`, `city/*.js`), with no build step. three.js
comes from the `org.webjars.npm:three` WebJar at `/webjars/three/...` (no version in the path, so Dependabot can
bump it), so the page needs nothing but the app. Lightning flashes at most three times a second (WCAG 2.3.1), and
not at all if your device asks for reduced motion, which also turns camera flights into cuts (it takes effect at
once, without a reload). The page draws a frame only when something changes, and stops its frame loop after a second
without a change, so an idle city costs nothing. Any dictionary works: buildings can have any number of storeys, and
without MANNER (314458) the page opens on the tallest tower.

Screen readers read out the buildings you choose, and why a search failed. Text over the city has a dark backing, so it
keeps WCAG AA contrast (1.4.3) even with a lit window behind it.

`index.html` asks for the dictionary and every module up front, rather than letting the browser find them one import
at a time. If you add or remove an import, or a new three.js does, `CityPageTest` fails and lists the modules that
`index.html`'s `modulepreload` links should name.

# Tests
- `mvn verify`: unit and API tests, plus JaCoCo coverage in `target/site/jacoco/`.
- `DockerImageIT` runs the real Docker image with Testcontainers (probes, dictionary, user, labels). It needs Docker
  and an image, and is skipped otherwise:
  `docker build -t combo:local . && mvn test-compile failsafe:integration-test failsafe:verify -Dcombo.image=combo:local`.
  CI runs it against the image it then publishes, together with `CityPageIT` (`-Pbrowser-tests`).
- `CityPageIT` drives the city page in headless Chromium with [Playwright](https://playwright.dev/java/): it loads
  and draws 13,947 buildings with no console errors, search agrees with the API (TABLET is 012250), the error and
  no-dictionary messages, the phone layout, the rain, the flash limit, and what screen readers hear. It also
  unit-tests the page's modules by importing them into the page, so there's no Node. Playwright's driver jar is
  220 MB, so the test and the dependency are in the `browser-tests` Maven profile, and `mvn verify`, the Dockerfile
  and the other CI jobs never download it. Install Chromium once, then run it against a running app or against the image:
  ```
  mvn -Pbrowser-tests test-compile exec:java -Dexec.mainClass=com.microsoft.playwright.CLI -Dexec.classpathScope=test -Dexec.args="install chromium"
  mvn -Pbrowser-tests test-compile failsafe:integration-test failsafe:verify -Dit.test=CityPageIT -Dcombo.url=http://localhost:8080
  mvn -Pbrowser-tests test-compile failsafe:integration-test failsafe:verify -Dcombo.image=combo:local
  ```
  With `-Dcombo.url`, run `mvn process-resources` after editing the page so the app serves the new files; the
  no-dictionary test needs `-Dcombo.image`. The last command runs `DockerImageIT` too, as CI does. A failing test
  saves a screenshot as `target/city-page-<test>.png`, which CI attaches to the run.
- `k8s/kind-test.sh IMAGE` deploys `k8s/` to a [kind](https://kind.sigs.k8s.io/) cluster running `IMAGE` instead of
  the published `:latest`, in its own namespace that enforces Pod Security "restricted". It checks the rollout
  (probes, at least two ready pods), that `combo-pdb` lets a drain take one pod at a time, that each pod's root
  filesystem is read-only with `/tmp` writable and no service account token, a number lookup through
  `combo-service`, that the service doesn't expose `/actuator/prometheus`, that the pod serves it where its
  `prometheus.io/*` annotations say, and that the heap is sized from the memory limit. It only uses the kind
  cluster's kubectl context, never your current one:
  `docker build -t combo:local . && kind create cluster && k8s/kind-test.sh combo:local`.
  CI runs it after `DockerImageIT`.
- `k6/load-test.js` is a [k6](https://grafana.com/docs/k6/) HTTP load test: 30 s ramping to 500 requests/s of random
  number lookups, word lookups and invalid input. It fails (exit code 99) on an unexpected status, a failed check,
  p95 over 50 ms or p99 over 200 ms, or requests k6 couldn't start on time because the server fell behind.
  With the app on port 8080: `k6 run k6/load-test.js`, or without installing k6:
  `docker run --rm -i -e BASE_URL=http://host.docker.internal:8080 grafana/k6:2.4.0 run - <k6/load-test.js`.
  CI runs it against the image last; the image is published only if all three image tests pass. The numbers are in the job summary.
- `mvn test-compile org.pitest:pitest-maven:mutationCoverage`: mutation testing with PIT, a minute or two.
  It makes small changes to the code and checks some test fails for each. Report: `target/pit-reports/index.html`.
  CI runs it too: the score is in the job summary and the report is attached to the run as `pit-report`.

# Docker
The image builds the jar itself, so no `mvn package` is needed first.

Usage:
- Build: `docker build -t combo:0.0.3 .`
- Run: `docker run -p 8080:8080 combo:0.0.3` (add `-p 8081:8081` for Actuator's metrics)

CI publishes every `main` build that passes the build and image tests to GitHub Container Registry, tagged
`sha-<short commit>` and `latest`. Every Monday, and on demand (Actions → Java CI with Maven → Run workflow), it
rebuilds `main` with that week's Alpine fixes (the Dockerfile runs `apk upgrade`), tests it the same way and publishes
it as `sha-<short commit>-<date>` and `latest`. A `sha-` tag never moves.
- `docker run -p 8080:8080 ghcr.io/pritesh1980/wordscombo:latest`

Only CI's publish job can push the image. It runs after the build and image tests, takes the tested image from the
docker job, and runs no build tools; every other job's token is read-only. Runs on `main` take turns, so `latest`
can't move back to an older commit.

Every published image carries two signed attestations: build provenance (this repo's workflow built it from that
commit) and an SBOM (SPDX: Alpine's packages, the JRE and every jar in the app). To check them:
`gh attestation verify oci://ghcr.io/pritesh1980/wordscombo:latest --owner Pritesh1980`.

# Releases
Push a tag `vX.Y.Z` on a commit of `main` (`git tag v1.2.0 && git push origin v1.2.0`). CI builds that commit as
version `X.Y.Z` (in the jar, `/actuator/info` and the image's `org.opencontainers.image.version` label), runs every
test as for `main`, publishes `ghcr.io/pritesh1980/wordscombo:X.Y.Z` with its attestations, and creates a GitHub
release with notes from the merged PRs, the image's digest and the SBOM. A release doesn't move `latest`, which
follows `main`. To run a release, deploy its version (or its digest) rather than `latest`, so every pod runs the same
build and `kubectl rollout undo` has a version to go back to.

# Swagger
OpenAPI docs via springdoc.
- http://localhost:8080/swagger-ui.html
- http://localhost:8080/v3/api-docs

# Kubernetes
The k8s folder has the deployment, `combo-service` and a disruption budget. The deployment runs two pods of the
published `ghcr.io/pritesh1980/wordscombo:latest`:
- **Probes:** `/readyz` and `/livez` on the API's port, after a startup probe that allows 3 minutes on a slow node.
- **Resources:** 512 MiB of memory (request and limit; the JVM's heap is 70% of it) and half a CPU requested,
  with no CPU limit.
- **Security:** it meets Pod Security "restricted": non-root, no capabilities, the default seccomp filter,
  a read-only root filesystem with `/tmp` on an `emptyDir`, and no service account token.
- **Availability:** `pdb.yml` keeps one pod serving through node drains; rollouts start a new pod before stopping
  an old one.

`combo-service` only exposes the API, so Prometheus scrapes each pod's port 8081; the pod's `prometheus.io/*`
annotations say where, for setups that use them. CI deploys all three files to a kind cluster before publishing an
image (`k8s/kind-test.sh`, see Tests).

To run a local build instead (e.g. Docker Desktop's cluster, which sees your images; for kind, first
`kind load docker-image combo:0.0.3`), change the pull policy too: with `:latest` it defaulted to `Always`, which
would look for `combo:0.0.3` on Docker Hub:
`kubectl patch deployment combo-deploy -p '{"spec":{"template":{"spec":{"containers":[{"name":"combo","image":"combo:0.0.3","imagePullPolicy":"IfNotPresent"}]}}}}'`

Usage examples:
- `kubectl apply -f k8s/`
- `kubectl get pods`
- `kubectl get deployments`
- `kubectl describe deployment combo-deploy`
- `kubectl scale --replicas=3 deployment/combo-deploy`
- `kubectl get poddisruptionbudget combo-pdb`
- `kubectl get services`
- `kubectl port-forward service/combo-service 8080:80`
- `kubectl port-forward deployment/combo-deploy 8081` (Actuator, on one pod)
- `kubectl delete -f k8s/`

# Licence
Copyright 2020–2026 Pritesh. Licensed under the [Apache License, Version 2.0](LICENSE).

Two data files keep their own terms:
- `words`: the `web2` list from BSD Unix, Webster's Second International (1934). The BSD README says
  "The 1934 copyright has lapsed, according to the supplier."
- `src/main/resources/word-frequency.txt`: counts from
  [wikipedia-word-frequency](https://github.com/IlyaSemenov/wikipedia-word-frequency), MIT licence,
  copyright 2015 Ilya Semenov. Its header carries the notice and says how the file was cut down.

The city page uses three.js (MIT), which the build takes from the `org.webjars.npm:three` WebJar.
