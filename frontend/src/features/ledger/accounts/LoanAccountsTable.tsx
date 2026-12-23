import { Chip, Stack } from '@mui/material';
import {
  Paper,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableRow,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { formatDate, formatMoney } from '../../../shared/format';
import { statusChipColor, type LoanAccountRow } from './loanAccountsApi';

export interface LoanAccountsTableProps {
  rows: readonly LoanAccountRow[];
  onSelect: (loanId: number) => void;
}

export function LoanAccountsTable({ rows, onSelect }: LoanAccountsTableProps) {
  const { t } = useTranslation(['loans']);

  return (
    <TableContainer component={Paper} variant="outlined" data-testid="loans-table">
      <Table size="small">
        <TableHead>
          <TableRow>
            <TableCell>{t('loans:list.columns.loanNumber')}</TableCell>
            <TableCell>{t('loans:list.columns.borrower')}</TableCell>
            <TableCell>{t('loans:list.columns.branch')}</TableCell>
            <TableCell>{t('loans:list.columns.product')}</TableCell>
            <TableCell>{t('loans:list.columns.agent')}</TableCell>
            <TableCell>{t('loans:list.columns.disbursedOn')}</TableCell>
            <TableCell>{t('loans:list.columns.closedOn')}</TableCell>
            <TableCell>{t('loans:list.columns.status')}</TableCell>
            <TableCell align="right">{t('loans:list.columns.dpd')}</TableCell>
            <TableCell align="right">{t('loans:list.columns.principal')}</TableCell>
            <TableCell align="right">{t('loans:list.columns.overdue')}</TableCell>
            <TableCell align="right">{t('loans:list.columns.penaltyOutstanding')}</TableCell>
            <TableCell align="right">{t('loans:list.columns.totalOutstanding')}</TableCell>
            <TableCell align="right">{t('loans:list.columns.totalCollected')}</TableCell>
          </TableRow>
        </TableHead>
        <TableBody>
          {rows.map((row) => (
            <TableRow
              key={row.loanId}
              hover
              onClick={() => onSelect(row.loanId)}
              sx={{ cursor: 'pointer' }}
              data-testid={`loan-row-${row.loanId}`}
            >
              <TableCell sx={{ fontWeight: 600, whiteSpace: 'nowrap' }}>{row.loanNumber}</TableCell>
              <TableCell>
                {row.borrowerName ? (
                  <Stack spacing={0.2}>
                    <Typography variant="body2">{row.borrowerName}</Typography>
                    {row.borrowerNumber ? (
                      <Typography variant="caption" color="text.secondary">
                        {row.borrowerNumber}
                      </Typography>
                    ) : null}
                  </Stack>
                ) : (
                  '—'
                )}
              </TableCell>
              <TableCell>{row.branchName}</TableCell>
              <TableCell>{row.productName}</TableCell>
              <TableCell>{row.agentName || '—'}</TableCell>
              <TableCell sx={{ whiteSpace: 'nowrap' }}>{formatDate(row.disbursedOn)}</TableCell>
              <TableCell sx={{ whiteSpace: 'nowrap' }}>
                {row.closedOn ? formatDate(row.closedOn) : '—'}
              </TableCell>
              <TableCell>
                <Chip
                  size="small"
                  label={t(`loans:status.${row.status}`, { defaultValue: row.status })}
                  color={statusChipColor(row.status)}
                  variant="outlined"
                />
              </TableCell>
              <TableCell align="right">{row.dpd}</TableCell>
              <TableCell align="right" sx={{ whiteSpace: 'nowrap' }}>
                {formatMoney(row.principal, { paise: 'always' })}
              </TableCell>
              <TableCell align="right" sx={{ whiteSpace: 'nowrap' }}>
                {formatMoney(row.overdueAmount, { paise: 'always' })}
              </TableCell>
              <TableCell align="right" sx={{ whiteSpace: 'nowrap' }}>
                {formatMoney(row.penaltyOutstanding, { paise: 'always' })}
              </TableCell>
              <TableCell align="right" sx={{ fontWeight: 600, whiteSpace: 'nowrap' }}>
                {formatMoney(row.totalOutstanding, { paise: 'always' })}
              </TableCell>
              <TableCell align="right" sx={{ whiteSpace: 'nowrap' }}>
                {formatMoney(row.totalCollected, { paise: 'always' })}
              </TableCell>
            </TableRow>
          ))}
        </TableBody>
      </Table>
    </TableContainer>
  );
}
