#!/usr/bin/env bash
# Deploys deployment.yml and service.yml to a kind cluster, running IMAGE in place of the published
# :latest, then checks that the rollout finishes (readiness passed, runAsNonRoot accepted the image)
# and that the service answers a number lookup through kubectl port-forward, as the README does.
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

forward_log=$(mktemp)
forward_pid=
finish() {
  status=$?
  if [ -n "$forward_pid" ]; then kill "$forward_pid" 2>/dev/null || true; fi
  if [ "$status" -ne 0 ]; then
    echo "--- kind test failed; cluster state:"
    k get deployment,replicaset,pod,service,endpointslice -o wide || true
    k describe pod -l app=combo || true
    k logs deployment/combo-deploy --tail=50 || true
    echo "--- port-forward output:"; cat "$forward_log"
  fi
  rm -f "$forward_log"
}
trap finish EXIT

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

# Port :80 is the service port; kubectl picks a free local port and maps it to the targetPort.
k port-forward service/combo-service :80 >"$forward_log" 2>&1 &
forward_pid=$!
port=
for _ in $(seq 30); do
  port=$(sed -nE 's/^Forwarding from 127\.0\.0\.1:([0-9]+) .*/\1/p' "$forward_log")
  [ -n "$port" ] && break
  sleep 1
done
[ -n "$port" ] || { echo "port-forward didn't start within 30s"; exit 1; }

expected='["HAMMER","HUMMER","RAMMER","RUMMER"]'
actual=$(curl -fsS "http://127.0.0.1:$port/combo/numbers/813358")
if [ "$actual" != "$expected" ]; then
  echo "expected $expected from /combo/numbers/813358, got $actual"
  exit 1
fi
echo "kind test passed: $image rolled out and combo-service answered $actual"
