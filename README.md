[![Build Status](https://pritesh1980.visualstudio.com/WordsCombo/_apis/build/status/Pritesh1980.wordsCombo?branchName=master)](https://pritesh1980.visualstudio.com/WordsCombo/_build/latest?definitionId=1&branchName=master)
# wordsCombo
Word Combination Generator

This project generates 6 digit numbers from words such that A=1, B=2...J=0, K=1 etc.
Additionally, it takes a 6 digit number and works out the possible words that this could have come from.

It is a simple app, mostly used so I can test unit testing frameworks, code coverage and profiling tools as well as various CI/CD pipelines - local and on Cloud platforms.

# Spring Boot
A Spring Boot 4 application on Java 21. Build and test with `mvn verify`, run with `mvn spring-boot:run`.

Endpoints (JSON):
- `GET /combo`: health check. 503 if the dictionary didn't load.
- `GET /combo/words/{word}`: e.g. `localhost:8080/combo/words/random` returns `[8,1,4,4,5,3]`
- `GET /combo/numbers/{number}`: e.g. `localhost:8080/combo/numbers/814453` returns `["RANDEM","RANDOM"]`

Invalid input returns 400 with `{"error": "..."}`.

Configuration:
- `combo.dictionary`: word list to load (default `/usr/share/dict/words`), e.g. `--combo.dictionary=words`
- `AWS_CODEGURU_PROFILER_ENABLED=false`: don't start AWS CodeGuru Profiler (it's on by default)
- `AWS_CODEGURU_PROFILER_GROUP_NAME`, `AWS_CODEGURU_PROFILER_TARGET_REGION` (falls back to `AWS_REGION`, then `eu-west-1`)

# Docker
The image builds the jar itself, so no `mvn package` is needed first.

Usage:
- Build: `docker build -t combo:0.0.2 .`
- Run: `docker run -p 8080:8080 -e AWS_CODEGURU_PROFILER_ENABLED=false combo:0.0.2`

# Swagger
OpenAPI docs via springdoc.
- http://localhost:8080/swagger-ui.html
- http://localhost:8080/v3/api-docs

# Kubernetes
Kubernetes deployment and service configurations are in the k8s folder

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
- `kubectl port-forward service/combo-service 8081:80`
- `kubectl delete deployment combo-deploy`
- `kubectl delete service combo-service`
- `kubectl delete service combo-service`