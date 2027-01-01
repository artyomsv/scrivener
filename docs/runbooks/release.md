# Make a release

Checked: 26 December 2026. Rules: [part 11, section 10](../spec/11-ci-cd-and-release.md#10-release). **Nobody has made a real release yet.** CI tests the scripts with small programs instead of GitHub (`ci/test-release-scripts.sh`).

> **What does not exist yet.** `images.yml` makes no candidate before E35-06, so step 2 stops with `no_candidate`. The job `publish` and the signature are not built, so step 6 does not make a release. Until then, do only the dry run of section 1.

This page is public. Keep names, addresses and the place of the keys outside the repository.

## 1. Dry run

It changes nothing, here and on GitHub. Each script needs one of two words: `--dry-run` only looks, `--real` makes the release. Without a word it refuses to run. Do the dry run before the first release and after each change of the scripts.

**With a double click, on Windows.** Open the folder `ci` of your clone and start `release-practice.cmd`. It does all steps below, and it stops one time: press Enter to start the dry run on GitHub, or close the window. It takes no words, so it can never make a real release. Your clone is on `master` afterwards. It needs Git for Windows at its usual place, Node and a login of `gh`.

**With commands** (who changes these steps changes `ci/release-practice.sh` too):

```bash
git switch master && git pull
gh --version                                   # 2.107.0 or newer
gh auth status                                 # you are logged in
version=$(node tools/changelog/changelog.mjs next)
ci/release-pr.sh "$version" --dry-run
gh workflow run release.yml                    # the dry run on GitHub
```

- The first script shows the text of the release, and what a real start would do.
- `release.yml` shows `release.json` in the summary of its run. Each `note` is a fault that would stop a real release. Before the first candidate, `no_candidate` and a red gate are normal.
- `ci/release-tag.sh <version> --dry-run` works after step 3 of section 2.

## 2. Release

You need about 9 minutes and the clicks, if the full run is green. Else add up to 45 minutes. Start with the newest scripts:

```bash
git switch master && git pull
```

| Step | Do | Time |
|---|---|---|
| 1 | Tell everybody: merge nothing that changes an image until the tag is set | - |
| 2 | `ci/release-pr.sh <version> --real`. It opens the pull request `Release <version>`, and starts the full run if the candidate has no green one | 1 min |
| 3 | Read the text. Wait for the green gates, then merge. **Then delete the branch:** `git push origin --delete release/v<version>`. Else the next release stops | 3 min |
| 4 | `ci/release-tag.sh <version> --real`. It waits for the gates of the release commit, and sets the tag there | 3 min |
| 5 | Wait for the job `check` of `release.yml`. If it says `full_run_missing`, wait for the full run and start this job again | 60 s |
| 6 | Read `release.json` in the summary. Then approve the environment `release`. **This is the release button** | - |
| 7 | Job `publish`. Then look at the release on GitHub | 60 s |

- `next` prints the smallest version. You may choose a larger one. A version is used once.
- Is the way back harder than CI can know? Add `--way-back restore --reason "<text>"` or `--way-back forward-only --reason "<text>"` in step 2 ([section 11.6](../spec/11-ci-cd-and-release.md#116-database-changes-and-the-way-back)). The reason is public.
- The scripts work in a copy, so your folder can hold other work.

## 3. Faults

| You see | It means | Do |
|---|---|---|
| `gh ... is too old` | An old `gh` cannot read our commit IDs | Update it |
| `node: command not found` | Node is not installed, or this window does not know it yet | Install Node with the main version in `ui/package.json` (`engines`). Then close the window and start again |
| `a release is open` | A branch `release/v...` is on GitHub | Is its pull request merged? Then only the branch is left: delete it with the command in the message. Is it open? Finish that release, or close it and delete the branch |
| `say --dry-run to only look, or --real ...` | A word is missing, so nothing happened | Start again with the word that you mean |
| `the changelog tool refuses this version` | The version is used or too small, or a fragment is wrong. The line above says which | Take the version of `next`, or repair the fragment on `master` |
| `master has no candidate: build_runs` | The images of the last merge are not ready | Wait about 10 minutes, start again |
| `master has no candidate:` and another code | See the table in [section 9.3](../spec/11-ci-cd-and-release.md#93-which-commit-needs-a-build) | Repair the cause. Nothing is changed on GitHub |
| `the pull request is not open, but the branch is there` | GitHub took only the branch | Delete the branch with the command in the message, start again |
| `origin is not artyomsv/scrivener`, or `(pushurl)` | Your folder sends to another place | Take a clone of `artyomsv/scrivener` |
| `the candidate or the full run cannot be read` | The answer is unknown, and unknown is never green. Nothing is changed | Wait some minutes, start again |
| `the commit is refused` | The secret scan or the file guard found something in the changelog | Repair the fragment on `master`, start again |
| `the branch cannot be pushed` | GitHub does not answer, you have no right, or somebody made the branch in the meantime | Look with `git ls-remote --heads origin 'refs/heads/release/*'`. No branch: start again. A branch: see `a release is open` |
| `the full run did not start` | The pull request is open, only the full run is missing | Do the command in the message. Do not start the script again |
| `This text is cut` in the pull request | The text is too long for GitHub | Read the whole text in `CHANGELOG.md` on the branch. After the merge it is on `master` |
| A gate of the release pull request is red | A machine or a server failed, or something in the release is wrong | Read the log of the red job. A machine or a server failed: `gh run rerun <run> --failed`. Else close the pull request, delete the branch, repair on `master`, start again |
| The full run is red | The candidate is not good, or a machine failed | Read the log. A machine failed: `gh run rerun <run> --failed`. Else it depends:<br>**Before the merge:** close the pull request, delete the branch, repair on `master`, start again.<br>**After the merge, without a tag:** set no tag. Repair on `master` and release the next version.<br>**With the tag:** do not approve and do not move the tag. Repair on `master` and release the next version |
| `no commit on master has this version` | The pull request is not merged | Step 3 |
| `a gate of this commit is red or did not end` | No tag is made | Open the red run. Start its job again only when a machine or a server failed. Somebody stopped the run: start it again with `gh run rerun <run>`. Else repair on `master` and release the next version |
| `the tag cannot be pushed` | GitHub does not answer, or somebody set the tag in the meantime. The script never moves a tag | Look with `git ls-remote --tags origin 'v<version>'`. No tag: start again. A tag: see the next row |
| `the tag ... exists already` | Somebody set it, or the last start did | Look at the run of `release.yml` |
| `foreign_critical` or `foreign_exception_bad` of the job `check` | An image of another maker has a known CRITICAL fault, or an accepted fault has ended. Lines with `look` name it | Do not approve. On `master`, take the repaired image, or write an entry into `ci/exceptions/foreign-images.yaml` with a reason and an end date. Then release the next version |
| `the list of known faults is older than 48 hours` in the log of the job `check`, or `the list of Java names is older` | The maker of the scanner database or its copy stands still. A new fault can be missing, so there is no result | Do not approve. Wait for a newer list, then start this job again |
| Another code of the job `check` | See the table in [section 10.2](../spec/11-ci-cd-and-release.md#102-job-check) | - |

**Something with an image was merged after step 2.** The release then has a new image commit, which needs its own candidate and its own full run: `gh workflow run nightly.yml -f commit=<image commit>`. The job `check` prints this command.

**The tag is set, but the release is wrong.** Do not move the tag and do not delete it. Do not approve. Release the next version.

## 4. Repair in a hurry

There is no shorter way with fewer checks. A repair takes about 70 minutes (T): pull request 10, candidate 10, full run 30 to 45, release 3.

1. Is the older version good? Then the way back is faster: [section 11.6](../spec/11-ci-cd-and-release.md#116-database-changes-and-the-way-back).
2. Does the older version have the same security fault? Then the deployment closes `web` until the repair is there.
3. Merge the repair with a fragment `fixed` or `security`. Wait for the candidate, then do section 2. The full run runs while the release pull request is open.
4. Is the fault in a package of the system? Then a new base comes first: `bases.yml`, its pull request, and then this way. Together about 90 minutes (T).

## 5. New release key

The key signs `release.json`. The deployment knows only the public key. It is decided with OQ10 if the private key is in the environment `release` or in a hardware key of the owner. **Nobody has done this section yet.**

**Planned change**

1. Make the new key. On a hardware key:

   ```bash
   ssh-keygen -t ed25519-sk -C docvault-release -f <file outside the repository>
   ```

   For the environment `release`: `ssh-keygen -t ed25519`, then put the private key into the environment, and delete the file.
2. In the deployment, a person adds the new public key. The old one stays there **only for the versions before the change**, each with the SHA-256 of its `release.json`. So the way back still works.
3. Make the next release. Check it with the new public key alone: `ci/release-verify.sh <folder> <public key>`.
4. Destroy the old private key. Write the day into the list outside the repository.

**After a leak, or when a key is lost**

1. Approve no release. In the deployment, take the old public key away at once. The running system goes on.
2. Did somebody else have the key? Then follow [R06](R06-leak-alarm-breach.md) too.
3. Compare each release since the possible leak with its run: the digests of `release.json` must be those in the log of the job `check`. A release that is different, or has no run, is false. Do not start it, and tell the deployment.
4. Do steps 1 to 4 of the planned change. For step 2, take only the versions that you compared.
