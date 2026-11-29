#!/usr/bin/env bash
# Run from Bash with Python 3. Pass credentials as environment variables.
set -euo pipefail
root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
exec "${PYTHON:-python3}" "$root/scripts/config-test.py" "$@"
