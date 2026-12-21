import { Chip } from '@mui/material';
import { useTranslation } from 'react-i18next';
import type { ReversalKind } from './reversalsApi';

export function ReversalKindChip({ kind }: { kind: ReversalKind }) {
  const { t } = useTranslation('ledger');
  return (
    <Chip
      size="small"
      variant="outlined"
      color={kind === 'CHEQUE_BOUNCE' ? 'warning' : 'default'}
      label={t(`reversal.kind.${kind}`)}
    />
  );
}
