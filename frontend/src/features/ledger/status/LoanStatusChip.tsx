import { Chip, type ChipProps } from '@mui/material';
import type { LoanStatusValue } from './loanStatusApi';

interface LoanStatusChipProps {
  status: LoanStatusValue;
  size?: ChipProps['size'];
}

export function LoanStatusChip({ status, size = 'small' }: LoanStatusChipProps) {
  switch (status) {
    case 'ACTIVE':
      return <Chip label={status} color="success" size={size} />;
    case 'OVERDUE':
      return <Chip label={status} color="warning" size={size} />;
    case 'NPA':
      return <Chip label={status} color="error" size={size} />;
    case 'WRITTEN_OFF':
      return (
        <Chip
          label={status}
          size={size}
          sx={{ bgcolor: '#7f1d1d', color: '#ffffff', fontWeight: 600 }}
        />
      );
    case 'CLOSED':
    case 'FORECLOSED':
    default:
      return <Chip label={status} color="default" size={size} />;
  }
}
