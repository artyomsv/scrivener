---
headline: The service has a key that signs the official sources
upgrade: config
---
- Set `DOCVAULT_CORPUS_SIGNING_KEY` to the path of a file with a key pair. Without it the service
  does not start. Part 09 of the specification, section 12.2, shows the three commands.
- For the local stack, run `deploy/local/init.sh` again. It makes the file.
- After a change of the key, `DOCVAULT_CORPUS_OLD_PUBLIC_KEYS` holds the paths of the old public
  keys, so that old signatures stay valid.
