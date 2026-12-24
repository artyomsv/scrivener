# Input: the array of ci/lock-packages.sh. Output: one object for each advisory of each library:
#   {blocks, ids, where, text}
# It blocks when it is HIGH or CRITICAL and has a fixed version, or when the library is malware.

def severe_words: ["HIGH", "CRITICAL"];

# PyPI reads "a_b", "a.b" and "A-B" as one name, and a lock file can hold another form than osv.dev.
def plain($ecosystem):
  ascii_downcase | if $ecosystem == "PyPI" then gsub("[-_.]+"; "-") else . end;

[ .[] as $library
  | $library.groups[] as $group
  | [$library.vulnerabilities[] | select(.id | IN($group.ids[]))] as $advisories
  | ($group.max_severity // "" | tonumber? // 0) as $score
  | [$advisories[].database_specific?.severity? | strings | ascii_upcase] as $words
  | [ $advisories[].affected[]?
      | select(.package.name // "" | plain($library.ecosystem) == ($library.name | plain($library.ecosystem)))
      | .ranges[]? | select(.type != "GIT") | .events[]?.fixed // empty ] as $fixed
  | ($group.ids + ($group.aliases // []) | unique) as $ids
  | any($ids[]; startswith("MAL-")) as $malware
  | ($score >= 7 or any($words[]; IN(severe_words[]))) as $severe
  | {
      blocks: ($malware or ($severe and $fixed != [])),
      $ids,
      where: $library.where,
      # In brackets, because an older jq takes no "+" in an object without them.
      text: ("\($library.name) \($library.version): \($ids | join(", ")), "
        + (if $malware then "malware"
           else "\(if $severe then "HIGH or CRITICAL" else "below HIGH" end), score \($score), "
             + (if $fixed == [] then "no fixed version" else "fixed in \($fixed | unique | join(", "))" end)
           end))
    } ]
