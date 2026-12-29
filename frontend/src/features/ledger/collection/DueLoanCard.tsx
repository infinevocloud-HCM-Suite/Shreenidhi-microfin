import CallIcon from '@mui/icons-material/Call';
import PaymentsIcon from '@mui/icons-material/Payments';
import WarningAmberIcon from '@mui/icons-material/WarningAmber';
import {
  Box,
  Button,
  Card,
  CardContent,
  Chip,
  Stack,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { Link as RouterLink } from 'react-router';
import { formatMoney } from '../../../shared/format';
import { statusChipColor } from '../accounts/loanAccountsApi';
import { LoanStatusChip } from '../status/LoanStatusChip';
import type { DueLoanRow } from './collectionApi';

interface DueLoanCardProps {
  row: DueLoanRow;
  queuedAmount?: number;
  canRecord: boolean;
  canViewPenalty: boolean;
  canViewLoanStatus: boolean;
  onCollect: (row: DueLoanRow) => void;
  onPenalties: (row: DueLoanRow) => void;
}

export function DueLoanCard({
  row,
  queuedAmount = 0,
  canRecord,
  canViewPenalty,
  canViewLoanStatus,
  onCollect,
  onPenalties,
}: DueLoanCardProps) {
  const { t } = useTranslation(['collection']);
  const isOpenLoan =
    row.loanStatus === 'ACTIVE' || row.loanStatus === 'OVERDUE' || row.loanStatus === 'NPA';

  return (
    <Card variant="outlined" data-testid={`due-card-${row.loanNumber}`}>
      <CardContent sx={{ '&:last-child': { pb: 2 } }}>
        <Stack spacing={1.25}>
          <Stack direction="row" justifyContent="space-between" alignItems="flex-start" spacing={1}>
            <Box>
              <Typography variant="subtitle1" fontWeight={700}>
                {row.loanNumber}
              </Typography>
              <Typography variant="body2" color="text.secondary">
                {row.borrowerName ?? '—'}
              </Typography>
              {row.agentName ? (
                <Typography variant="caption" color="text.secondary" display="block">
                  {t('collection:dues.columns.heldBy')}: {row.agentName}
                </Typography>
              ) : null}
            </Box>
            <Stack alignItems="flex-end" spacing={0.5}>
              <Chip
                size="small"
                color={statusChipColor(row.collectionStatus)}
                label={t(`collection:status.${row.collectionStatus}`, {
                  defaultValue: row.collectionStatus,
                })}
              />
              {queuedAmount > 0 ? (
                <Chip
                  size="small"
                  color="warning"
                  variant="outlined"
                  data-testid={`due-card-queued-${row.loanNumber}`}
                  label={t('collection:offline.queuedChip', {
                    amount: formatMoney(queuedAmount),
                  })}
                />
              ) : null}
              {canViewLoanStatus ? (
                <Box
                  component={RouterLink}
                  to={`/app/loans/status?loanId=${row.loanId}`}
                  data-testid={`due-card-status-link-${row.loanId}`}
                  sx={{
                    textDecoration: 'none',
                    minWidth: 44,
                    minHeight: 44,
                    display: 'inline-flex',
                    alignItems: 'center',
                    justifyContent: 'flex-end',
                  }}
                >
                  <LoanStatusChip status={row.loanStatus} />
                </Box>
              ) : (
                <LoanStatusChip status={row.loanStatus} />
              )}
            </Stack>
          </Stack>

          <Stack direction="row" justifyContent="space-between" alignItems="baseline">
            <Box>
              <Typography variant="caption" color="text.secondary">
                {t('collection:dues.columns.totalDue')}
              </Typography>
              <Typography variant="h6" fontWeight={700}>
                {formatMoney(row.totalDue)}
              </Typography>
            </Box>
            <Stack alignItems="flex-end">
              <Typography variant="caption" color="text.secondary">
                {t('collection:dues.columns.todayEmi')}: {formatMoney(row.todayEmiDue)}
              </Typography>
              <Typography variant="caption" color="text.secondary">
                {t('collection:dues.columns.overdueEarlier')}: {formatMoney(row.overdueEarlierDue)}
              </Typography>
              {row.paidToday > 0 ? (
                <Typography variant="caption" color="success.main">
                  {t('collection:dues.columns.paidToday')}: {formatMoney(row.paidToday)}
                </Typography>
              ) : null}
            </Stack>
          </Stack>

          <Stack direction="row" spacing={1} flexWrap="wrap" useFlexGap>
            {row.borrowerPhone ? (
              <Button
                component="a"
                href={`tel:${row.borrowerPhone}`}
                variant="outlined"
                size="medium"
                startIcon={<CallIcon />}
                sx={{ minHeight: 44 }}
              >
                {t('collection:actions.call')}
              </Button>
            ) : null}
            {canRecord && isOpenLoan ? (
              <Button
                variant="contained"
                size="medium"
                startIcon={<PaymentsIcon />}
                onClick={() => onCollect(row)}
                sx={{ minHeight: 44 }}
              >
                {t('collection:actions.collect')}
              </Button>
            ) : null}
            {canViewPenalty ? (
              <Button
                variant="outlined"
                size="medium"
                startIcon={<WarningAmberIcon />}
                onClick={() => onPenalties(row)}
                sx={{ minHeight: 44 }}
              >
                {t('collection:actions.penalties')}
              </Button>
            ) : null}
          </Stack>
        </Stack>
      </CardContent>
    </Card>
  );
}

