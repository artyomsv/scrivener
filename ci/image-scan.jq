# Input: the JSON report of Trivy for one image or one parts list. $where is the name of the image.
# Output: one object for each finding:
#   {blocks, ids, where, text}
# An ID with "@<version>" is there too. An exception with it ends when the version changes.
# It blocks when it is HIGH or CRITICAL and has a fixed version.

[ .Results[]? | .Vulnerabilities[]?
  | (.FixedVersion // "") as $fixed
  | {
      blocks: ((.Severity | IN("HIGH", "CRITICAL")) and $fixed != ""),
      ids: ([.VulnerabilityID, "\(.VulnerabilityID)@\(.InstalledVersion)"] + (.VendorIDs // []) | unique),
      $where,
      # One finding is one line, also in the log and in an issue.
      text: ("\(.PkgName) \(.InstalledVersion): \(.VulnerabilityID), \(.Severity), "
        + (if $fixed == "" then "no fixed version" else "fixed in \($fixed)" end)
        | gsub("[[:cntrl:]\u2028\u2029]"; "_"))
    } ]
| unique
