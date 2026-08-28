# Local k3s deployment

The setup targets `k3s v1.36.3+k3s1` and uses the self-contained Helm chart in
`helm/janus-backend`. No external Helm repositories are required.

`install.sh` installs k3s through its official installer and therefore needs
root privileges. Review the script, then run it only on an isolated development
machine:

```sh
sudo ./infra/k3s/install.sh
```

Build the backend image, import it into the k3s containerd image store and
install or update the chart:

```sh
./infra/k3s/deploy.sh
```

The default namespace is `janus-dev`, and the default Helm release and all
resources are prefixed with `janus-`. Override `JANUS_NAMESPACE`,
`JANUS_RELEASE`, `JANUS_IMAGE` or `KUBECONFIG` when needed.

The values file deliberately contains local-development credentials. Override
all database/cache credentials and application security keys for any shared environment:

```sh
helm upgrade --install janus-backend ./helm/janus-backend \
  --namespace janus-dev --create-namespace \
  --set-string postgresql.auth.password='replace-me' \
  --set-string mongodb.auth.password='replace-me' \
  --set-string redis.auth.password='replace-me' \
  --set-string backend.auth.sessionEncryptionKey='replace-with-at-least-16-characters' \
  --set-string backend.rateLimit.auditHashKey='replace-with-at-least-16-characters'
```
