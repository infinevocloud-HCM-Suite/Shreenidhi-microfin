import { describe, expect, it } from 'vitest';
import type { CentreCollectionLoanRow } from './centreCollectionApi';
import {
  analyzeBatchSelection,
  buildSubmitPayloadItems,
  isAcceptableDraftInput,
  parsePaiseIfPositive,
  type RowCollectionDraft,
} from './centreCollectionUtils';

function makeRow(overrides: Partial<CentreCollectionLoanRow> = {}): CentreCollectionLoanRow {
  return {
    loanId: 1,
    loanNumber: 'GL-001',
    borrowerId: 10,
    borrowerName: 'Meena',
    borrowerPhone: '9845000001',
    leader: false,
    loanStatus: 'ACTIVE',
    instalmentAmount: 500,
    todayEmiDue: 500,
    overdueEarlierDue: 0,
    instalmentDue: 500,
    instalmentOutstanding: 2000,
    penaltyDue: 0,
    bounceDue: 0,
    feeDue: 0,
    chargesDue: 0,
    totalDue: 500,
    maxCollectible: 2000,
    overdueInstalments: 0,
    nextDueDate: '2026-12-30',
    paidToday: 0,
    collectionStatus: 'DUE',
    pastTenure: false,
    ...overrides,
  };
}

describe('T-53 centreCollectionUtils (FE-U2)', () => {
  it('parses decimal text to exact integer paise without float drift', () => {
    expect(parsePaiseIfPositive('0.10')).toBe(10);
    expect(parsePaiseIfPositive('0.20')).toBe(20);
    expect(parsePaiseIfPositive('1250.5')).toBe(125050);
    expect(parsePaiseIfPositive('0.00')).toBeNull();
    expect(parsePaiseIfPositive('-10')).toBeNull();
    expect(parsePaiseIfPositive('10.123')).toBeNull();
    expect(isAcceptableDraftInput('123.45')).toBe(true);
    expect(isAcceptableDraftInput('123.456')).toBe(false);
  });

  it('computes batch totals accurately and catches missing references or exceeded max', () => {
    const rows = [
      makeRow({ loanId: 1, loanNumber: 'GL-1', maxCollectible: 1000 }),
      makeRow({ loanId: 2, loanNumber: 'GL-2', maxCollectible: 500 }),
      makeRow({ loanId: 3, loanNumber: 'GL-3', loanStatus: 'CLOSED', maxCollectible: 0 }),
    ];
    const drafts: Record<number, RowCollectionDraft> = {
      1: { amountText: '100.10', mode: 'CASH', reference: '', emiOnly: false },
      2: { amountText: '200.20', mode: 'UPI', reference: '', emiOnly: false },
      3: { amountText: '500.00', mode: 'CASH', reference: '', emiOnly: false },
    };

    const summary = analyzeBatchSelection(rows, drafts, 'CASH');
    expect(summary.selectedCount).toBe(2);
    expect(summary.totalAmount).toBe(300.3);
    expect(summary.missingRefLoanIds).toEqual([2]);
    expect(summary.exceedsMaxLoanIds).toEqual([]);

    drafts[2] = { amountText: '600.00', mode: 'UPI', reference: 'UTR-9', emiOnly: true };
    const over = analyzeBatchSelection(rows, drafts, 'CASH');
    expect(over.exceedsMaxLoanIds).toEqual([2]);
  });

  it('reuses requestId for identical signatures and regenerates when amount or mode changes', () => {
    const rows = [makeRow({ loanId: 11 })];
    const drafts: Record<number, RowCollectionDraft> = {
      11: { amountText: '500', mode: 'CASH', reference: 'ignored', emiOnly: true },
    };
    const meta = { emiOnlyAllowed: false, receiptDate: null, reason: null, collectedBy: null };

    const first = buildSubmitPayloadItems(rows, drafts, 'CASH', meta, {});
    expect(first.items).toHaveLength(1);
    expect(first.items[0].amount).toBe('500.00');
    expect(first.items[0].reference).toBeNull();
    expect(first.items[0].emiOnly).toBe(false);

    const retry = buildSubmitPayloadItems(rows, drafts, 'CASH', meta, first.nextRequestIds);
    expect(retry.items[0].requestId).toBe(first.items[0].requestId);

    const changed = buildSubmitPayloadItems(
      rows,
      { 11: { amountText: '550', mode: 'CASH', reference: '', emiOnly: false } },
      'CASH',
      meta,
      retry.nextRequestIds,
    );
    expect(changed.items[0].requestId).not.toBe(first.items[0].requestId);
    expect(changed.items[0].amount).toBe('550.00');
  });
});
