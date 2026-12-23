# Spike 1, steps 6 and 7: key derivation

Throwaway code for part 10, section 19.1. It is never merged. All codes and keys here are test values and open nothing.

| Question | Where |
|---|---|
| Does Tink open a value that is sealed to a pair from `DeriveKeyPair`? Do the RFC 9180 values pass? | `java/`, command `vectors` |
| Do a browser and Java make the same unlock key and public key from one `TEST-` code? | `browser/run.mjs`, then `java/`, command `compare` |

- The workflow `spike-1-crypto.yml` runs everything. The commands are there.
- RFC 9180 values: [`test-vectors.json`](https://github.com/cfrg/draft-irtf-cfrg-hpke/blob/5f503c564da00b0687b3de75f1dfbdfc4079ad31/test-vectors.json) of the RFC authors. `load.sh` loads it at this commit and checks its SHA-256.
- `jars.sha256`: the hashes that Maven Central publishes. It publishes no SHA-256 for `protobuf-java` and `jsr305`; for these two the published SHA-1 was compared.
- Each comparison runs again with one planted fault and must then fail.

Not tested: WebKit on macOS or iOS, which uses another crypto library than WebKit on Linux. GitHub gave no macOS machine in three tries. The run on a phone with Safari covers this.

## By hand on a phone (open)

1. Serve the folder `browser/` over HTTPS with a certificate that the phone trusts. Without HTTPS a browser has no WebCrypto, except on `localhost`.
2. Open the page, enter the `TEST-` code that it shows, press "Compare". It must say `SAME: unlock key and public key`.
3. Reload the page and do it again.
4. Change one character. It must say `REFUSED: check group`.
5. Write down the system, the browser and their versions. The page shows the text that the browser sends about itself.
