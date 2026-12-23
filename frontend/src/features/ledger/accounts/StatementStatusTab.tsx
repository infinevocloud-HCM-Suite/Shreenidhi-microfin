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
import { formatDateTime } from '../../../shared/format';
import { statusChipColor, type StatusHistoryRow } from './loanAccountsApi';

export interface StatementStatusTabProps {
  history: readonly StatusHistoryRow[];
}

export function StatementStatusTab({ history }: StatementStatusTabProps) {
  const { t } = useTranslation(['loans']);

  if (history.length === 0) {
    return <Alert severity="info">{t('loans:statement.history.empty')}</Alert>;
  }

  return (
    <TableContainer component={Paper} variant="outlined" data-testid="statement-history-table">
      <Table size="small">
        <TableHead>
          <TableRow>
            <TableCell>{t('loans:statement.history.changedAt')}</TableCell>
            <TableCell>{t('loans:statement.history.fromStatus')}</TableCell>
            <TableCell>{t('loans:statement.history.toStatus')}</TableCell>
            <TableCell>{t('loans:statement.history.changedBy')}</TableCell>
            <TableCell>{t('loans:statement.history.reason')}</TableCell>
          </TableRow>
        </TableHead>
        <TableBody>
          {history.map((h, idx) => (
            <TableRow key={`${h.changedAt}-${h.toStatus}-${idx}`}>
              <TableCell sx={{ whiteSpace: 'nowrap' }}>{formatDateTime(h.changedAt)}</TableCell>
              <TableCell>
                {h.fromStatus ? (
                  <Chip
                    size="small"
                    label={t(`loans:status.${h.fromStatus}`, { defaultValue: h.fromStatus })}
                    color={statusChipColor(h.fromStatus)}
                    variant="outlined"
                  />
                ) : (
                  '—'
                )}
              </TableCell>
              <TableCell>
                <Chip
                  size="small"
                  label={t(`loans:status.${h.toStatus}`, { defaultValue: h.toStatus })}
                  color={statusChipColor(h.toStatus)}
                  variant="outlined"
                />
              </TableCell>
              <TableCell>{h.changedByName || '—'}</TableCell>
              <TableCell>{h.reason || '—'}</TableCell>
            </TableRow>
          ))}
        </TableBody>
      </Table>
    </TableContainer>
  );
}
