import { Chip, type ChipProps } from '@mui/material';
import { useTranslation } from 'react-i18next';
import type { ForeclosureStatus } from './foreclosureApi';

interface Props {
  status: ForeclosureStatus;
  expired?: boolean;
  size?: ChipProps['size'];
}

export function ForeclosureStatusChip({ status, expired = false, size = 'small' }: Props) {
  const { t } = useTranslation('ledger');

  if (status === 'APPROVED' && expired) {
    return (
      <Chip
        size={size}
        color="warning"
        label={t('foreclosure.status.APPROVED_EXPIRED')}
        data-status="APPROVED_EXPIRED"
      />
    );
  }
  if (status === 'APPROVED') {
    return (
      <Chip
        size={size}
        color="info"
        label={t('foreclosure.status.APPROVED_TODAY')}
        data-status="APPROVED_TODAY"
      />
    );
  }
  if (status === 'SETTLED') {
    return (
      <Chip
        size={size}
        color="success"
        label={t('foreclosure.status.SETTLED')}
        data-status="SETTLED"
      />
    );
  }
  if (status === 'REJECTED') {
    return (
      <Chip
        size={size}
        color="default"
        label={t('foreclosure.status.REJECTED')}
        data-status="REJECTED"
      />
    );
  }
  return (
    <Chip
      size={size}
      color="warning"
      variant="outlined"
      label={t('foreclosure.status.REQUESTED')}
      data-status="REQUESTED"
    />
  );
}
