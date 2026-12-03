## General

* One logical change per commit. When a request contains multiple
  independently useful changes, commit each separately, even if they touch
  the same code. Use a single commit only when the changes depend on each
  other to work correctly. For example, showing an empty-sync message and
  adding Back-button cancellation belong in separate commits.
* Do not add dependencies without getting explicit approval from a human
* NEVER skip presubmits
* Do not commit local paths or MAC addresses, including the watchy MAC address

## Commit message

* Max 72 characters per line, for both first line and body
* First line short description
* Further commit message elaborates on why with examples where possible
