---
upgrade: config
refs: artyomsv/scrivener#139
---
- The local stack starts SeaweedFS 4.58 as its S3 storage, with TLS.
- Run `deploy/local/init.sh` again before the next start: it makes the new secret `s3_admin`.
  Without it the stack does not start. The files that exist stay as they are.
