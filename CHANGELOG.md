# Changelog

## 2026.5

- Strip and dejitter `Gate.onlyIf` block gates per flavour (incl. nested lambda bodies and gate-local classes)
- Strip and dejitter `Gate.getOnlyIf` value gates
- Resolve statically imported `Gate` calls in dejittering
- Fix nested value-gate expansion in dejitterers
- Fix #51: drop imports of flavour-removed classes in Kotlin dejittering
