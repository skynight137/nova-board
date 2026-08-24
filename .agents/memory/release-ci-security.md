# Release pipeline and CI security

## Pull-request secret boundary

PR validation builds only unsigned/debug artifacts and must never expose signing files, signing passwords, GPG material, or release tokens to PR-controlled code. Same-repository pull requests can modify build scripts just like forks — branch trust is not a secret boundary. Signed APK preparation and publication live in the protected release workflow; test the PR workflow for both absence of secrets and presence of a useful debug artifact.

## Signing certificate verification

Keep `ANDROID_CERTIFICATE_SHA256` verification in the release pipeline even for manual GitHub Releases installs: a download digest plus detached GPG signature does not replace Android's signing identity. The check catches a wrong/replaced keystore before publication and preserves install-over-existing-release behavior. Removing it requires intentionally migrating app identity and update/signing strategy together.

## Certificate fingerprint formatting

Normalize both sides at the comparison boundary: strip whitespace and colons from the configured fingerprint and from `apksigner verify --print-certs` output before comparing. Build-tools versions differ in colon formatting, which fails CI-only identity checks on valid keystores. Keep the original secret format in configuration/docs.

## Release fixture parsing

Synthetic Gradle fixtures used by release-script tests must preserve exact parser-expected formatting, including column-1 `rootProject.name` lines. An indentation change makes fixtures fail before the behavior under test with misleading assertions. Compare fixture output against the parser's input contract before changing release logic.
