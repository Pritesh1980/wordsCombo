#!/usr/bin/env bash
# Deploys k8s/ (deployment.yml, service.yml, pdb.yml) to a kind cluster, running IMAGE in place of the
# published :latest, in a namespace that enforces Pod Security "restricted". Then checks that:
# - the rollout finishes with every replica ready (probes passed, the pods meet "restricted");
# - there are at least two replicas, and the disruption budget lets a drain take one at a time;
# - each pod's root filesystem is read-only, /tmp is writable, and no service account token is mounted;
# - the service answers a number lookup through kubectl port-forward, as the README does, but not
#   /actuator/prometheus, and a pod serves metrics where its prometheus.io annotations say;
# - the JVM sized its heap from the pod's memory limit.
#
# Usage: k8s/kind-test.sh IMAGE
#   Needs a running kind cluster; KIND_CLUSTER_NAME picks it (default "kind").
#   Locally: docker build -t combo:local . && kind create cluster && k8s/kind-test.sh combo:local
set -euo pipefail

image=${1:?usage: k8s/kind-test.sh IMAGE}
cluster=${KIND_CLUSTER_NAME:-kind}
namespace=combo-kind-test
cd "$(dirname "$0")"

# Every call names the kind cluster's context and the test's own namespace, so the script can't touch
# whatever cluster the current context points at, or anything else in it.
k() { kubectl --context "kind-$cluster" --namespace "$namespace" "$@"; }

forward_dir=$(mktemp -d)
forward_pids=
finish() {
  status=$?
  for pid in $forward_pids; do kill "$pid" 2>/dev/null || true; done
  if [ "$status" -ne 0 ]; then
    echo "--- kind test failed; cluster state:"
    k get deployment,replicaset,pod,service,endpointslice,poddisruptionbudget -o wide || true
    k describe pod -l app=combo || true
    k get events --sort-by=.lastTimestamp | tail -20 || true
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

# Start clean, so a re-run with a rebuilt image of the same tag gets new pods. The namespace enforces
# Pod Security "restricted": the API server refuses pods that could run as root, keep capabilities,
# escalate privileges or skip seccomp.
k delete namespace "$namespace" --ignore-not-found --wait
k create namespace "$namespace"
k label namespace "$namespace" \
  pod-security.kubernetes.io/enforce=restricted pod-security.kubernetes.io/warn=restricted

# "warn" makes apply say what "enforce" will refuse, so fail now rather than at the rollout timeout.
applied=$(k patch --local -f deployment.yml -o yaml \
  -p "{\"spec\":{\"template\":{\"spec\":{\"containers\":[{\"name\":\"combo\",\"image\":\"$image\",\"imagePullPolicy\":\"Never\"}]}}}}" \
  | k apply -f - 2>&1)
echo "$applied"
if grep -q 'would violate PodSecurity' <<<"$applied"; then
  echo "deployment.yml doesn't meet Pod Security \"restricted\""
  exit 1
fi
k apply -f service.yml -f pdb.yml

k rollout status deployment/combo-deploy --timeout=3m

replicas=$(k get deployment/combo-deploy -o jsonpath='{.spec.replicas}')
ready=$(k get deployment/combo-deploy -o jsonpath='{.status.readyReplicas}')
if [ "$replicas" -lt 2 ] || [ "$ready" != "$replicas" ]; then
  echo "expected at least 2 replicas, all ready; got $ready ready of $replicas"
  exit 1
fi

# With every pod ready, the budget lets a drain take one of them. Its status trails the pods by a moment.
for _ in $(seq 30); do
  allowed=$(k get poddisruptionbudget/combo-pdb -o jsonpath='{.status.disruptionsAllowed}' 2>/dev/null || true)
  [ "$allowed" = 1 ] && break
  sleep 1
done
if [ "$allowed" != 1 ]; then
  echo "expected combo-pdb to allow 1 disruption with all $replicas pods ready, got ${allowed:-no budget}"
  exit 1
fi

for pod in $(k get pod -l app=combo -o jsonpath='{.items[*].metadata.name}'); do
  root_options=$(k exec "$pod" -- awk '$2 == "/" { print $4 }' /proc/mounts)
  if [[ $root_options != ro,* ]]; then
    echo "$pod's root filesystem should be read-only, but is mounted ${root_options%%,*}"
    exit 1
  fi
  if ! k exec "$pod" -- sh -c 'touch /tmp/written && rm /tmp/written'; then
    echo "$pod can't write to /tmp, where Tomcat and the JVM keep their files"
    exit 1
  fi
  if k exec "$pod" -- test -e /var/run/secrets/kubernetes.io/serviceaccount/token; then
    echo "$pod has a service account token, which the app never uses"
    exit 1
  fi
done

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

# Without -XX:MaxRAMPercentage (in the Dockerfile) the JVM caps its heap at a quarter of the limit and
# leaves the rest unused. G1 reports its maximum on the old generation; the other pools report -1.
limit=$(k get deployment/combo-deploy -o jsonpath='{.spec.template.spec.containers[0].resources.limits.memory}')
limit_mib=${limit%Mi}
if ! [[ $limit_mib =~ ^[0-9]+$ ]]; then
  echo "expected a memory limit in Mi on the combo container, got '${limit:-none}'"
  exit 1
fi
heap_mib=$(awk '/^jvm_memory_max_bytes\{area="heap"/ && $NF > 0 { sum += $NF } END { printf "%d", sum / 1048576 }' <<<"$metrics")
if [ "$heap_mib" -lt $(( limit_mib * 60 / 100 )) ]; then
  echo "expected a maximum heap of at least 60% of the ${limit_mib} MiB limit, got ${heap_mib} MiB"
  exit 1
fi

echo "kind test passed: $image rolled out $replicas pods under Pod Security \"restricted\" (read-only root," \
  "no service account token, heap ${heap_mib} of ${limit_mib} MiB), combo-pdb allows 1 disruption," \
  "combo-service answered $actual but not /actuator/prometheus, and a pod serves metrics on port" \
  "$scrape_port at $scrape_path"
