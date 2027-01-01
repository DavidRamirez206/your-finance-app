# ADR-0045 — Standard versions of the app

- **Status:** accepted
- **Date:** 2026-12-31
- **Deciders:** product owner

## Context

Every push to `master` of the Android repository created a release with the tag `v1.1.1-6`: the version name and the
version code. In the standard (SemVer) a hyphen means a pre-release, so the final versions looked like previous ones,
and a push that did not change the version released it again.

## Decision drivers

- The versions follow the standard: `MAJOR.MINOR.PATCH`.
- What is published to be tried is told apart from what is final.
- Google Play takes each version code once, and only upwards.

## Options considered

### Option 1 — Final versions from `master`, pre-releases from `develop`

- `master` releases `v1.2.0`; `develop`, `v1.2.0-7`, a pre-release of the version that comes.
- One place for the number: `versionName` of the app.

### Option 2 — Only `master`, with the version code apart from the tag

- The same final versions, and nothing to try before them but what each developer builds.

### Option 3 — A number worked out from the commits

- Nobody raises it by hand, but a commit with the wrong type changes the version.

## Decision outcome

Chosen: option 1. The patch goes up with corrections only, the minor with something new and the major when something stops
being compatible. The workflow of the Android repository reads `versionName`, compares it with the last final version and
writes the notes from the commits (`feat`, `perf` and `fix`).

## Consequences

- A push to `master` without a higher version passes its tests and releases nothing.
- The files are named as the tag: `yourfinanceapp-1.2.0.aab` from `master`, `yourfinanceapp-1.2.0-7.aab` from `develop`
  (product owner, 2026-12-31). The version code of a final version is in the text of its release.
- `develop` has to exist, and to be allowed in the `release` environment, which holds the signing key.
- A release of `develop` takes the rules from the branch of the same name of this repository, or from `master` without one.
- The tags `v1.0.0-4`, `v1.1.0-5` and `v1.1.1-6` stay as they are.
