# Extra #23
Manual sync with official upstream beta only. No automatic merge.
Debug Logs is adapted from luqmanfadlli/NuvioMobile-Enhanced, GPL-3.0, commit ce591d05ae3486dd5fef1cd750d29ebadb7dc690. Preserve license and attribution.
Testing branch builds retain the permanent signing certificate and package ID. Publish a release only after validation, with tag extra-<actual APK versionCode>, asset Nuvio-Extra-arm64.apk, not marked prerelease. The updater accepts only such releases. No release is created by this commit.
Plugin log capture does not change scraper logic; URLs are intentionally reduced to origins, and common credential patterns are redacted. Do not share raw logs without reviewing. More instrumentation outside plugin runtime may be added separately.
