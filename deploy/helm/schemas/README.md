# Schemas of Kubernetes

One file for each kind of object in the chart, for Kubernetes 1.30.14, the oldest minor version that a node may have (part 09, section 14.7). `ci/test-chart.sh` gives them to kubeconform, so this check loads nothing from the internet. An object without a file here is red.

The files are unchanged copies of the folder `v1.30.14-standalone-strict` of [yannh/kubernetes-json-schema](https://github.com/yannh/kubernetes-json-schema), commit `d1c4696e4196b30341bd6831f1eaead0585ce936`. `SHA256SUMS` holds their hashes. For a new kind, take its file from the same commit and folder:

```bash
sha256sum *.json >SHA256SUMS
```
