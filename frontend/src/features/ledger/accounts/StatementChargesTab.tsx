import {
  Alert,
  Chip,
  Paper,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableRow,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { formatDate, formatMoney } from '../../../shared/format';
import { statusChipColor, type ChargeRow } from './loanAccountsApi';

export interface StatementChargesTabProps {
  charges: readonly ChargeRow[];
}

export function StatementChargesTab({ charges }: StatementChargesTabProps) {
  const { t } = useTranslation(['loans']);

  if (charges.length === 0) {
    return <Alert severity="info">{t('loans:statement.charges.empty')}</Alert>;
  }

  return (
    <TableContainer component={Paper} variant="outlined" data-testid="statement-charges-table">
      <Table size="small">
        <TableHead>
          <TableRow>
            <TableCell>{t('loans:statement.charges.type')}</TableCell>
            <TableCell>{t('loans:statement.charges.chargedOn')}</TableCell>
            <TableCell>{t('loans:statement.charges.scope')}</TableCell>
            <TableCell align="right">{t('loans:statement.charges.amount')}</TableCell>
            <TableCell align="right">{t('loans:statement.charges.paid')}</TableCell>
            <TableCell align="right">{t('loans:statement.charges.balance')}</TableCell>
            <TableCell>{t('loans:statement.charges.status')}</TableCell>
            <TableCell>{t('loans:statement.charges.reason')}</TableCell>
            <TableCell>{t('loans:statement.charges.approvedBy')}</TableCell>
          </TableRow>
        </TableHead>
        <TableBody>
          {charges.map((ch) => (
            <TableRow key={ch.chargeId}>
              <TableCell>{t(`loans:chargeType.${ch.chargeType}`, { defaultValue: ch.chargeType })}</TableCell>
              <TableCell sx={{ whiteSpace: 'nowrap' }}>{formatDate(ch.chargedOn)}</TableCell>
              <TableCell>
                {ch.installmentSeqNo !== null
                  ? t('loans:statement.charges.instalmentSeq', { seq: ch.installmentSeqNo })
                  : t('loans:statement.charges.loanLevel')}
              </TableCell>
              <TableCell align="right" sx={{ whiteSpace: 'nowrap' }}>
                {formatMoney(ch.amount, { paise: 'always' })}
              </TableCell>
              <TableCell align="right" sx={{ whiteSpace: 'nowrap' }}>
                {formatMoney(ch.paidAmount, { paise: 'always' })}
              </TableCell>
              <TableCell align="right" sx={{ whiteSpace: 'nowrap' }}>
                {formatMoney(ch.balance, { paise: 'always' })}
              </TableCell>
              <TableCell>
                <Chip
                  size="small"
                  label={t(`loans:status.${ch.derivedStatus}`, { defaultValue: ch.derivedStatus })}
                  color={statusChipColor(ch.derivedStatus)}
                  variant="outlined"
                />
              </TableCell>
              <TableCell>{ch.reason || '—'}</TableCell>
              <TableCell>{ch.approvedByName || '—'}</TableCell>
            </TableRow>
          ))}
        </TableBody>
      </Table>
    </TableContainer>
  );
}
