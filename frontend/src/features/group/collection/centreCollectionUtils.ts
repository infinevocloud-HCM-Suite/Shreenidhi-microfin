import type {
  CentreCollectionItemRequest,
  CentreCollectionLoanRow,
} from './centreCollectionApi';

export interface RowCollectionDraft {
  amountText: string;
  mode: string;
  reference: string;
  emiOnly: boolean;
}

export interface RequestIdEntry {
  signature: string;
  requestId: string;
}

export interface BatchSelectionSummary {
  selectedCount: number;
  totalAmount: number;
  invalidAmountLoanIds: number[];
  exceedsMaxLoanIds: number[];
  missingRefLoanIds: number[];
}

const POSITIVE_DECIMAL_RE = /^\d+(?:\.\d{1,2})?$/;
const NON_NEGATIVE_DRAFT_RE = /^\d*(?:\.\d{0,2})?$/;

export function isOpenLoanStatus(status: CentreCollectionLoanRow['loanStatus']): boolean {
  return status === 'ACTIVE' || status === 'OVERDUE' || status === 'NPA';
}

export function isAcceptableDraftInput(raw: string): boolean {
  return raw === '' || NON_NEGATIVE_DRAFT_RE.test(raw);
}

export function parsePaiseIfPositive(raw: string): number | null {
  const trimmed = raw.trim();
  if (!trimmed || !POSITIVE_DECIMAL_RE.test(trimmed)) {
    return null;
  }
  const [wholePart, fracPart = ''] = trimmed.split('.');
  const paise = Number(wholePart) * 100 + Number(fracPart.padEnd(2, '0'));
  return Number.isFinite(paise) && paise > 0 ? paise : null;
}

export function toDecimalText(amount: number): string {
  if (!Number.isFinite(amount) || amount <= 0) {
    return '';
  }
  return amount.toFixed(2);
}

export function createRowRequestId(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  return `req-${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 10)}`;
}

export function analyzeBatchSelection(
  rows: CentreCollectionLoanRow[],
  drafts: Record<number, RowCollectionDraft>,
  defaultMode: string,
): BatchSelectionSummary {
  let selectedCount = 0;
  let totalPaise = 0;
  const invalidAmountLoanIds: number[] = [];
  const exceedsMaxLoanIds: number[] = [];
  const missingRefLoanIds: number[] = [];

  for (const row of rows) {
    if (!isOpenLoanStatus(row.loanStatus)) continue;
    const draft = drafts[row.loanId];
    if (!draft) continue;
    const trimmed = draft.amountText.trim();
    if (!trimmed) continue;

    // Treat literal zero ("0" / "0.00") as skipped rather than invalid
    if (/^0+(?:\.0{1,2})?$/.test(trimmed)) {
      continue;
    }

    const paise = parsePaiseIfPositive(trimmed);
    if (paise === null) {
      invalidAmountLoanIds.push(row.loanId);
      continue;
    }

    const maxPaise = Math.round(row.maxCollectible * 100);
    if (paise > maxPaise) {
      exceedsMaxLoanIds.push(row.loanId);
    }

    const mode = draft.mode || defaultMode || 'CASH';
    if (mode !== 'CASH' && !draft.reference.trim()) {
      missingRefLoanIds.push(row.loanId);
    }

    selectedCount += 1;
    totalPaise += paise;
  }

  return {
    selectedCount,
    totalAmount: totalPaise / 100,
    invalidAmountLoanIds,
    exceedsMaxLoanIds,
    missingRefLoanIds,
  };
}

export function buildSubmitPayloadItems(
  rows: CentreCollectionLoanRow[],
  drafts: Record<number, RowCollectionDraft>,
  defaultMode: string,
  meta: {
    emiOnlyAllowed: boolean;
    receiptDate: string | null;
    reason: string | null;
    collectedBy: number | null;
  },
  previousRequestIds: Record<number, RequestIdEntry>,
): {
  items: CentreCollectionItemRequest[];
  nextRequestIds: Record<number, RequestIdEntry>;
} {
  const items: CentreCollectionItemRequest[] = [];
  const nextRequestIds: Record<number, RequestIdEntry> = { ...previousRequestIds };

  for (const row of rows) {
    if (!isOpenLoanStatus(row.loanStatus)) continue;
    const draft = drafts[row.loanId];
    if (!draft) continue;
    const paise = parsePaiseIfPositive(draft.amountText);
    if (paise === null) continue;

    const amount = (paise / 100).toFixed(2);
    const mode = draft.mode || defaultMode || 'CASH';
    const trimmedRef = draft.reference.trim();
    const reference = mode === 'CASH' ? null : trimmedRef || null;
    const emiOnly = meta.emiOnlyAllowed ? Boolean(draft.emiOnly) : false;

    const signature = JSON.stringify({
      loanId: row.loanId,
      amount,
      mode,
      reference,
      emiOnly,
      receiptDate: meta.receiptDate,
      reason: meta.reason,
      collectedBy: meta.collectedBy,
    });

    const prev = previousRequestIds[row.loanId];
    const requestId = prev && prev.signature === signature ? prev.requestId : createRowRequestId();
    nextRequestIds[row.loanId] = { signature, requestId };

    items.push({
      loanId: row.loanId,
      requestId,
      amount,
      mode,
      reference,
      emiOnly,
    });
  }

  return { items, nextRequestIds };
}
