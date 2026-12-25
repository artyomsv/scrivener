---
headline: A Helm chart describes the app for Kubernetes
upgrade: config
refs: artyomsv/scrivener#381
---
- `deploy/helm/docvault` makes three namespaces that permit no traffic, and starts `web` and
  `vault-service`. It does not work on a cluster yet: the permitted network paths come later.
- A stage gives its host names, the images by digest, and the names of Secrets that exist already. The
  file `examples/production.yaml` in the chart shows each of them.
