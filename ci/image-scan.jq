# Input: the JSON report of Trivy for one image or one parts list. $where is the name of the image.
# Output: one object for each finding:
#   {blocks, ids, where, text}
# It blocks when it is HIGH or CRITICAL and has a fixed version.

[ .Results[]? | .Vulnerabilities[]?
  | (.FixedVersion // "") as $fixed
  | {
      blocks: ((.Severity | IN("HIGH", "CRITICAL")) and $fixed != ""),
      ids: ([.VulnerabilityID] + (.VendorIDs // []) | unique),
      $where,
      text: ("\(.PkgName) \(.InstalledVersion): \(.VulnerabilityID), \(.Severity), "
        + (if $fixed == "" then "no fixed version" else "fixed in \($fixed)" end))
    } ]
| unique
