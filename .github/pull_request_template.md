## T-xx: <title>
**Spec:** `docs/features/T-xx-<slug>/spec.md`

### Changes
- DB:
- API (endpoints + actions):
- UI:

### Differs from legacy
-

### Test evidence
<!-- summary table from node .claude/scripts/run-tests.js -->

### Deploy notes
- [ ] Contains migration V<n> (back up first)
- [ ] New actions seeded:

### Checklist
- [ ] Targets `develop`
- [ ] Every endpoint has `@PreAuthorize(hasAuthority(...))`
- [ ] Money is BigDecimal; interest on 360 days; balances only via the ledger
- [ ] No secrets or customer data
