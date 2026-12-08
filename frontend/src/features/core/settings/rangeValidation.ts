export interface EditableRangeRow {
  minAmount: string;
  maxAmount: string;
  tenuresMonths: number[];
}

export interface RangeRowError {
  rowIndex: number;
  field: 'minAmount' | 'maxAmount' | 'tenuresMonths';
  code: 'rangeStart' | 'rangeEnd' | 'rangeGap' | 'rangeOrder' | 'rangeTenures';
  expected?: number;
}

function parseWholeRupee(raw: string): number | null {
  const trimmed = raw.trim();
  if (!/^\d+$/.test(trimmed)) return null;
  const n = Number(trimmed);
  return Number.isSafeInteger(n) && n > 0 ? n : null;
}

export function validateRangesClient(
  productMinRaw: string,
  productMaxRaw: string,
  rows: readonly EditableRangeRow[],
): RangeRowError[] {
  const errors: RangeRowError[] = [];
  if (rows.length === 0) {
    return errors;
  }

  const productMin = parseWholeRupee(productMinRaw);
  const productMax = parseWholeRupee(productMaxRaw);

  rows.forEach((row, idx) => {
    const min = parseWholeRupee(row.minAmount);
    const max = parseWholeRupee(row.maxAmount);

    if (min === null) {
      errors.push({ rowIndex: idx, field: 'minAmount', code: 'rangeOrder' });
    }
    if (max === null || (min !== null && max < min)) {
      errors.push({ rowIndex: idx, field: 'maxAmount', code: 'rangeOrder' });
    }
    if (
      row.tenuresMonths.length === 0 ||
      row.tenuresMonths.some((t) => !Number.isInteger(t) || t < 1 || t > 60)
    ) {
      errors.push({ rowIndex: idx, field: 'tenuresMonths', code: 'rangeTenures' });
    }

    if (idx === 0 && productMin !== null && min !== null && min !== productMin) {
      errors.push({ rowIndex: 0, field: 'minAmount', code: 'rangeStart', expected: productMin });
    }
    if (idx > 0) {
      const prevMax = parseWholeRupee(rows[idx - 1].maxAmount);
      if (prevMax !== null && min !== null && min !== prevMax + 1) {
        errors.push({
          rowIndex: idx,
          field: 'minAmount',
          code: 'rangeGap',
          expected: prevMax + 1,
        });
      }
    }
    if (idx === rows.length - 1 && productMax !== null && max !== null && max !== productMax) {
      errors.push({ rowIndex: idx, field: 'maxAmount', code: 'rangeEnd', expected: productMax });
    }
  });

  return errors;
}
