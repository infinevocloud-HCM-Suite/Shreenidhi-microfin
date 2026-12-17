import { Chip, type ChipProps } from '@mui/material';
import { useTranslation } from 'react-i18next';
import type { LoanStatusValue } from './loanStatusApi';

interface LoanStatusChipProps {
  status: LoanStatusValue;
  size?: ChipProps['size'];
}

export function LoanStatusChip({ status, size = 'small' }: LoanStatusChipProps) {
  const { t } = useTranslation('ledger');
  const label = t(`status.chip.${status}`, { defaultValue: status });
  const common = { label, size, 'data-status': status } as const;
  switch (status) {
    case 'ACTIVE':
      return <Chip {...common} color="success" />;
    case 'OVERDUE':
      return <Chip {...common} color="warning" />;
    case 'NPA':
      return <Chip {...common} color="error" />;
    case 'WRITTEN_OFF':
      return <Chip {...common} sx={{ bgcolor: '#7f1d1d', color: '#ffffff', fontWeight: 600 }} />;
    case 'CLOSED':
    case 'FORECLOSED':
    default:
      return <Chip {...common} color="default" />;
  }
}
