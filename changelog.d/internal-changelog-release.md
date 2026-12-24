- Each change of a product file is written down in a fragment. A new command joins the fragments
  into `CHANGELOG.md` and `releases.json`, two more check a release and print its text, and the
  local hook refuses a wrong fragment before the commit.
