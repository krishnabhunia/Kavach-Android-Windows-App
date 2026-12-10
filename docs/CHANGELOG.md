# Changelog

## Next version (not released yet)

### Fixed
- Updated Android compatibility, explicit backup exclusions and translatable labels to remove lint warnings.
- Encrypted local clearing and sender cursors now require durable-write acknowledgement.
- Updated Python test/telemetry dependencies, Windows packaging and CI tooling to remove deprecations.
- Added an offscreen launch/navigation/DPAPI check of the actual packaged Windows executable and fail-on-warning build validation.

The initial stable version remains 1.0.0; CI determines the next beta suffix automatically.
<!-- closes: #9 -->
