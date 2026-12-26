# Our images (part 11, section 9). "ci/build.sh" gives the values and calls it from the top folder:
#
#   ci/build.sh images          all images
#   ci/build.sh images web      one image
#
# T-ARC-15 compares the names with README 3.3 and part 09, section 7.1. The images stay on this
# machine as "<name>:local". Nothing here pushes.

# The full commit ID
variable "COMMIT" {}

# Foreign images with their digest, from deploy/images.lock
variable "FOREIGN_JRE" {}
variable "FOREIGN_NGINX" {}
variable "FOREIGN_ALPINE" {}
variable "FOREIGN_PYTHON" {}

group "default" {
  targets = ["vault-service", "web", "ops-tools", "docproc"]
}

# No version: nobody knows it when the commit is built.
function "labels" {
  params = [title]
  result = {
    "org.opencontainers.image.title"    = title
    "org.opencontainers.image.revision" = COMMIT
    "org.opencontainers.image.licenses" = "All rights reserved"
    # Links a pushed image to this repository
    "org.opencontainers.image.source" = "https://github.com/artyomsv/scrivener"
  }
}

target "_common" {
  context   = "."
  platforms = ["linux/amd64"]
}

# The newest packages of the system, so never from a cache. Docker wants the values of all FROM lines
# of the file, also for one target.
target "_base" {
  inherits   = ["_common"]
  dockerfile = "deploy/images/bases.Dockerfile"
  pull       = true
  no-cache   = true
  output     = ["type=cacheonly"]
  args = {
    FOREIGN_JRE    = FOREIGN_JRE
    FOREIGN_NGINX  = FOREIGN_NGINX
    FOREIGN_ALPINE = FOREIGN_ALPINE
    FOREIGN_PYTHON = FOREIGN_PYTHON
  }
}

# An image only copies finished files, so its build has no network.
target "_image" {
  inherits = ["_common"]
  network  = "none"
  output   = ["type=docker"]
}

target "base-jre" {
  inherits = ["_base"]
  target   = "base-jre"
}

target "base-web" {
  inherits = ["_base"]
  target   = "base-web"
}

target "base-ops" {
  inherits = ["_base"]
  target   = "base-ops"
}

target "docproc-base" {
  inherits = ["_base"]
  target   = "docproc-base"
}

target "vault-service" {
  inherits   = ["_image"]
  dockerfile = "deploy/images/java.Dockerfile"
  target     = "vault-service"
  contexts   = { base-jre = "target:base-jre" }
  args       = { COMMIT = COMMIT }
  labels     = labels("vault-service")
  tags       = ["vault-service:local"]
}

target "web" {
  inherits   = ["_image"]
  dockerfile = "deploy/images/web.Dockerfile"
  contexts   = { base-web = "target:base-web" }
  labels     = labels("web")
  tags       = ["web:local"]
}

target "ops-tools" {
  inherits   = ["_image"]
  dockerfile = "deploy/images/ops.Dockerfile"
  contexts   = { base-ops = "target:base-ops" }
  labels     = labels("ops-tools")
  tags       = ["ops-tools:local"]
}

target "docproc" {
  inherits   = ["_image"]
  dockerfile = "deploy/images/docproc.Dockerfile"
  contexts   = { docproc-base = "target:docproc-base" }
  labels     = labels("docproc")
  tags       = ["docproc:local"]
}
