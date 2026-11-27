#!/usr/bin/env sh
set -eu
if [ "$#" -ne 1 ]; then
  printf 'Usage: %s <absolute-path-to-tfvars>\n' "$0" >&2
  exit 2
fi
cd "$(dirname "$0")/../terraform"
terraform init
terraform validate
terraform plan -var-file="$1"
