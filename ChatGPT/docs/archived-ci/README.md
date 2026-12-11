# Archived standalone Firebase CI workflows

These files were copied byte-for-byte from `main` at commit `d439a437a4bc880ba9d7eef0368bf6857168fa98`. They are documentation, **not executable GitHub Actions workflows**.

The repository standard requires exactly one active workflow at `.github/workflows/build-release.yml`. That workflow now additionally checks the Kotlin sender and receiver Android builds and the Electron Windows build, while continuing to produce the approved Java/Python/HTTPS beta ZIP.

The former `kavach-release.yml` contains separate Firebase packaging/publishing behavior, retained for reference only. The HTTPS release **does not distribute** the Kotlin/Firebase/Electron binaries or apply Firebase credentials. Those components remain in source and can be built independently.

Any future unified distribution of both incompatible stacks needs a separately approved release/UX design. Do not run both release pipelines against the same tag or assume the Android package identifiers can upgrade one another.
