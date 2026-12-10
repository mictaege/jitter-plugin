# Changelog

## 2026.9

- Fix false-positive dangling-reference violations for method references in removed gated code: neutralize the `$deserializeLambda$` case when its bootstrap handle points at a removed class/member (e.g. `ImportOrder::getCarrier` / `ImportOrder::getPaperInvoiceType` in an `@OnlyIf` method), including several method references in the same removed method

## 2026.8

- Fix false-positive dangling-reference violation for method references in removed gated code: neutralize the \$deserializeLambda\$ case when its bootstrap handle points at a removed class/member (e.g. `ImportOrder::getCarrier` in an `@OnlyIf` method)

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
