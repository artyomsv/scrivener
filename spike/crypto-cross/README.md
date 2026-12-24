# Spike 2: Java and Python open each other's data (E02-10)

Throwaway code. Never merged. CI runs it: `.github/workflows/spike-2-crypto.yml`.

| File | Job |
|---|---|
| `python/suite1.py` | The Python side as one file: raw keys, `lock`, `seal`, `stream`. A trial of `docproc/crypto.py` |
| `java/Suite1.java` | The same functions with Tink for Java. Its jars are the ones of `vault-crypto` |
| `python/cross.py`, `java/Cross.java`, `java/Checks.java` | The same tests on both sides |
| `java/Rfc9180.java` | The steps of RFC 9180, adapted from spike 1 |
| `classpath.init.gradle.kts` | Gives the locked and checked jars of `vault-crypto` |
| `run.sh` | Runs all, and plants a fault for each side |

The fixed values are read from part 01, section 21.2, so they are not copied here.
