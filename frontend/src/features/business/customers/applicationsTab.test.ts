import { describe, expect, it } from 'vitest';
import { formatDate, formatMoney } from '../../../shared/format';
import { hasAnyAction } from '../../core/auth/useCan';
import type { CustomerApplicationRow, CustomerGuaranteeRow } from './customersApi';

describe('CustomerProfilePage Applications tab', () => {
  it('gates the Applications tab on pipeline.application.view', () => {
    expect(hasAnyAction(['customer.view', 'pipeline.application.view'], 'pipeline.application.view')).toBe(true);
    expect(hasAnyAction(['customer.view'], 'pipeline.application.view')).toBe(false);
  });

  it('formats application and guarantee rows consistently', () => {
    const app: CustomerApplicationRow = {
      id: 1,
      applicationNumber: 'B01/26-27/00001',
      productName: 'Business Standard',
      requestedAmount: 50000,
      currentStage: 'DOCUMENTS',
      stageStatus: 'PENDING',
      status: 'IN_PROGRESS',
      appliedOn: '2026-12-22',
    };
    const guarantee: CustomerGuaranteeRow = {
      applicationId: 2,
      applicationNumber: 'B01/26-27/00002',
      borrowerName: 'Ramesh Rao',
      seqNo: 1,
      status: 'IN_PROGRESS',
      currentStage: 'DOCUMENTS',
      appliedOn: '2026-12-21',
    };

    expect(formatMoney(app.requestedAmount)).toContain('50,000');
    expect(formatDate(app.appliedOn)).toBe('22-12-2026');
    expect(formatDate(guarantee.appliedOn)).toBe('21-12-2026');
  });
});
