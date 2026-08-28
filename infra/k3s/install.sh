#!/usr/bin/env sh
set -eu

# Installs the pinned k3s version for an isolated local development machine.
# Review https://get.k3s.io before running this privileged installer.
JANUS_K3S_VERSION=${JANUS_K3S_VERSION:-v1.36.3+k3s1}

curl -sfL https://get.k3s.io \
  | INSTALL_K3S_VERSION="$JANUS_K3S_VERSION" \
    INSTALL_K3S_EXEC="server --write-kubeconfig-mode=644" \
    sh -

k3s kubectl wait --for=condition=Ready nodes --all --timeout=180s
