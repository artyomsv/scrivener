---
headline: The app connects to the S3 storage and deletes files whose time has come
upgrade: config
refs: artyomsv/scrivener#269
---
- An operator sets new values without a default: `docvault.storage.endpoint` (only `https`), `docvault.storage.region`, `docvault.storage.key-id`, `docvault.storage.secret-file` (file with the secret of the S3 key), `docvault.storage.buckets.vault` and `docvault.storage.buckets.control`. `docvault.storage.ca` (file with the CA of the storage) is needed only without a public certificate. The local stack has them already.
- In the Helm chart the new values are `storage.region`, `storage.appKeyId` and the name of the Secret `secrets.storageApp` (key `secret`). The names of the live buckets can hold no dot.
- The start stops with `storage_config_not_valid` when a value is missing or has a wrong form, a file is missing or empty, or both buckets have the same name.
- While the storage gives no answer, the app runs but is not ready. The log has `storage_away` and later `storage_back`. Deletions wait and are tried again each minute.
