# Changelog

## 2026.7

- Make Gate stripping/dejittering safe in any code position

## 2026.6

- Fix cross-family dependency versions: reference shared version via project.version instead of hardcoded literals (2026.5 POMs pointed at 2026.4)

# Changelog

## 2026.5

- Strip and dejitter `Gate.onlyIf` block gates per flavour (incl. nested lambda bodies and gate-local classes)
- Strip and dejitter `Gate.getOnlyIf` value gates
- Resolve statically imported `Gate` calls in dejittering
- Fix nested value-gate expansion in dejitterers
- Fix #51: drop imports of flavour-removed classes in Kotlin dejittering
