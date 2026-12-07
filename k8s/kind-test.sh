#!/usr/bin/env bash
# Deploys deployment.yml and service.yml to a kind cluster, running IMAGE in place of the published
# :latest, then checks that the rollout finishes (readiness passed, runAsNonRoot accepted the image),
# that the service answers a number lookup through kubectl port-forward, as the README does, but not
# /actuator/prometheus, and that the pod serves metrics where its prometheus.io annotations say.
#
# Usage: k8s/kind-test.sh IMAGE
#   Needs a running kind cluster; KIND_CLUSTER_NAME picks it (default "kind").
#   Locally: docker build -t combo:local . && kind create cluster && k8s/kind-test.sh combo:local
set -euo pipefail

image=${1:?usage: k8s/kind-test.sh IMAGE}
cluster=${KIND_CLUSTER_NAME:-kind}
cd "$(dirname "$0")"

# Every call names the kind cluster's context, so the script can't touch whatever cluster the
# current context points at.
k() { kubectl --context "kind-$cluster" "$@"; }

forward_dir=$(mktemp -d)
forward_pids=
finish() {
  status=$?
  for pid in $forward_pids; do kill "$pid" 2>/dev/null || true; done
  if [ "$status" -ne 0 ]; then
    echo "--- kind test failed; cluster state:"
    k get deployment,replicaset,pod,service,endpointslice -o wide || true
    k describe pod -l app=combo || true
    k logs deployment/combo-deploy --tail=50 || true
    echo "--- port-forward output:"; cat "$forward_dir"/* 2>/dev/null || true
  fi
  rm -rf "$forward_dir"
}
trap finish EXIT

# forward TARGET PORT: port-forwards to TARGET's PORT on a local port kubectl picks, and sets
# local_port to it.
forward() {
  local log
  log="$forward_dir/$(echo "$1-$2" | tr / -).log"
  k port-forward "$1" ":$2" >"$log" 2>&1 &
  forward_pids="$forward_pids $!"
  for _ in $(seq 30); do
    local_port=$(sed -nE 's/^Forwarding from 127\.0\.0\.1:([0-9]+) .*/\1/p' "$log")
    [ -n "$local_port" ] && return
    sleep 1
  done
  echo "port-forward to $1 port $2 didn't start within 30s"
  exit 1
}

# kind nodes can't see the host's images, so copy it in. imagePullPolicy Never makes the test fail
# rather than quietly pull something else (for :latest, Kubernetes would pull from GHCR).
kind load docker-image "$image" --name "$cluster"

# Start clean, so a re-run with a rebuilt image of the same tag gets a new pod.
k delete deployment/combo-deploy service/combo-service --ignore-not-found
k patch --local -f deployment.yml -o yaml \
  -p "{\"spec\":{\"template\":{\"spec\":{\"containers\":[{\"name\":\"combo\",\"image\":\"$image\",\"imagePullPolicy\":\"Never\"}]}}}}" \
  | k apply -f -
k apply -f service.yml

k rollout status deployment/combo-deploy --timeout=2m

# Port 80 is the service port; kubectl maps it to the targetPort.
forward service/combo-service 80
service_port=$local_port

expected='["HAMMER","HUMMER","RAMMER","RUMMER"]'
actual=$(curl -fsS "http://127.0.0.1:$service_port/combo/numbers/813358")
if [ "$actual" != "$expected" ]; then
  echo "expected $expected from /combo/numbers/813358, got $actual"
  exit 1
fi

# The service maps only the API's port; Actuator is on the pod's management port.
code=$(curl -sS -o /dev/null -w '%{http_code}' "http://127.0.0.1:$service_port/actuator/prometheus")
if [ "$code" != 404 ]; then
  echo "expected 404 from /actuator/prometheus through combo-service, got $code"
  exit 1
fi

# Scrape a pod the way its annotations tell Prometheus to.
annotation() { k get deployment/combo-deploy -o "jsonpath={.spec.template.metadata.annotations.prometheus\.io/$1}"; }
scrape_port=$(annotation port)
scrape_path=$(annotation path)
: "${scrape_port:?deployment.yml has no prometheus.io/port annotation}" "${scrape_path:?or no prometheus.io/path}"
forward deployment/combo-deploy "$scrape_port"
# Into a variable, not piped to grep -q: grep exiting early would fail curl, and pipefail with it.
metrics=$(curl -fsS "http://127.0.0.1:$local_port$scrape_path")
if ! grep -q '^jvm_memory_used_bytes' <<<"$metrics"; then
  echo "no JVM metrics from the pod at port $scrape_port, path $scrape_path"
  exit 1
fi
echo "kind test passed: $image rolled out, combo-service answered $actual but not /actuator/prometheus," \
  "and the pod serves metrics on port $scrape_port at $scrape_path"
