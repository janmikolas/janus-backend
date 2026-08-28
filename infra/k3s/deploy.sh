#!/usr/bin/env sh
set -eu

JANUS_NAMESPACE=${JANUS_NAMESPACE:-janus-dev}
JANUS_RELEASE=${JANUS_RELEASE:-janus-backend}
JANUS_IMAGE=${JANUS_IMAGE:-janus-backend:dev}
JANUS_KUBECONFIG=${KUBECONFIG:-/etc/rancher/k3s/k3s.yaml}

SCRIPT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
BACKEND_DIR=$(CDPATH= cd -- "$SCRIPT_DIR/../.." && pwd)
CHART_DIR="$BACKEND_DIR/helm/janus-backend"

command -v docker >/dev/null 2>&1 || { echo "docker is required" >&2; exit 1; }
command -v helm >/dev/null 2>&1 || { echo "helm is required" >&2; exit 1; }
command -v k3s >/dev/null 2>&1 || { echo "k3s is required; run infra/k3s/install.sh first" >&2; exit 1; }

cd "$BACKEND_DIR"
./gradlew --no-daemon quarkusBuild
docker build \
  --file "$BACKEND_DIR/src/main/docker/Dockerfile.jvm" \
  --tag "$JANUS_IMAGE" \
  "$BACKEND_DIR"

# k3s/containerd has a separate image store from Docker.
if [ "$(id -u)" -eq 0 ]; then
  docker save "$JANUS_IMAGE" | k3s ctr images import -
else
  docker save "$JANUS_IMAGE" | sudo k3s ctr images import -
fi

KUBECONFIG="$JANUS_KUBECONFIG" helm upgrade --install "$JANUS_RELEASE" "$CHART_DIR" \
  --namespace "$JANUS_NAMESPACE" \
  --create-namespace \
  --set-string backend.image.repository="${JANUS_IMAGE%:*}" \
  --set-string backend.image.tag="${JANUS_IMAGE##*:}" \
  --wait \
  --timeout 5m

echo "Run: kubectl --kubeconfig $JANUS_KUBECONFIG -n $JANUS_NAMESPACE port-forward service/janus-backend 8080:8080"
