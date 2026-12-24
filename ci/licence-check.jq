# Input: the array of ci/lock-packages.sh. Arguments:
#   $permitted  [{place, licence}] of ci/licences/permitted
#   $known      [{registry, library, licence}] of ci/licences/known
#   $shipped    ["<registry> <name> <version>"], the libraries that are in an image
# Output: {libraries: [{registry, name, version, shipped, licence, permitted, read, where, known}],
#   unused: [rows of $known that no library needs]}

def unknown: IN("non-standard", "UNKNOWN", "");
def names: [scan("[A-Za-z0-9.+-]+") | select(IN("AND", "OR", "WITH") | not)];

# An SPDX expression without "(" and ")". <yes> and <no> stand for a part that is decided already.
def simple($good):
  any(split(" OR ")[]; all(split(" AND ")[] | sub("^ +"; "") | sub(" +$"; ""); . == "<yes>" or (. as $name | $good | index($name)) != null));

def decided($good):
  if test("\\([^()]*\\)") then
    capture("^(?<before>.*)\\((?<inside>[^()]*)\\)(?<after>.*)$")
    | .before + (if .inside | simple($good) then "<yes>" else "<no>" end) + .after
    | decided($good)
  else simple($good) end;

def permits($good): (test("[<>]") | not) and decided($good);

# A POM with more than one licence lets the user choose one. In the other registries each one counts.
def all_good($registry; $good):
  if $registry == "Maven" then any(.[]; unknown | not) and any(.[]; permits($good))
  else . != [] and all(.[]; permits($good)) end;

def row_for($library):
  first($known[] | select(.registry == $library.ecosystem
    and (.library as $name | if $name | endswith("*") then $library.name | startswith($name[:-1])
      else $library.name == $name end))) // null;

[ group_by([.ecosystem, .name, .version])[]
  | .[0] as $library
  | ("\($library.ecosystem) \($library.name) \($library.version)" | IN($shipped[])) as $shipped
  | [$permitted[] | select($shipped == false or .place == "image") | .licence] as $good
  | $library.licences as $said
  | ($said | all_good($library.ecosystem; $good)) as $ok
  | (if $ok or ($said != [] and all($said[]; unknown | not)) then null else row_for($library) end) as $row
  | (if $row then [$row.licence] else $said end) as $licences
  | {
      registry: $library.ecosystem,
      name: $library.name,
      version: $library.version,
      $shipped,
      permitted: ($ok or ($row != null and ($licences | all(permits($good))))),
      # The first one that we may use. The texts for the images need one name.
      licence: (first($licences[] | names[] | select(. as $name | $good | index($name))) // ""),
      read: (if $licences == [] then "no licence" else $licences | join(", ") end),
      where: ([.[].where] | unique),
      known: ($row.library // null)
    } ]
| . as $libraries
| {
    $libraries,
    unused: [$known[] | select([.registry, .library] | IN($libraries[] | select(.known) | [.registry, .known]) | not)
      | "\(.registry) \(.library)"]
  }
