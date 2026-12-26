---
headline: The Helm chart takes the images, the version and the commit from release.json
upgrade: config
refs: artyomsv/scrivener#388
---
- New required value: `release`, the content of `release.json`. The values `vaultService.image`, `web.image`
  and `opsTools.image` are gone. The file `examples/production.yaml` in the chart shows the command.
- A new version alone restarts no pod.
- For copies of the images in another registry there are `registry.address` and `registry.pullSecret`.
