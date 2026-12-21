import { Chip } from '@mui/material';
import { useTranslation } from 'react-i18next';
import type { ReversalStatus } from './reversalsApi';

const STATUS_COLOR: Record<ReversalStatus, 'warning' | 'success' | 'error' | 'default'> = {
  PENDING: 'warning',
  APPROVED: 'success',
  REJECTED: 'error',
  CANCELLED: 'default',
};

export function ReversalStatusChip({ status }: { status: ReversalStatus }) {
  const { t } = useTranslation('ledger');
  return (
    <Chip
      size="small"
      variant="outlined"
      color={STATUS_COLOR[status]}
      label={t(`reversal.status.${status}`)}
    />
  );
}
