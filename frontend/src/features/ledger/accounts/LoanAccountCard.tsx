import { Card, CardActionArea, CardContent, Chip, Grid, Stack, Typography } from '@mui/material';
import { useTranslation } from 'react-i18next';
import { formatDate, formatMoney } from '../../../shared/format';
import { statusChipColor, type LoanAccountRow } from './loanAccountsApi';

export interface LoanAccountCardProps {
  row: LoanAccountRow;
  onSelect: (loanId: number) => void;
}

export function LoanAccountCard({ row, onSelect }: LoanAccountCardProps) {
  const { t } = useTranslation(['loans']);

  return (
    <Card variant="outlined" data-testid={`loan-card-${row.loanId}`}>
      <CardActionArea onClick={() => onSelect(row.loanId)}>
        <CardContent>
          <Stack spacing={1}>
            <Stack direction="row" justifyContent="space-between" alignItems="center" spacing={1}>
              <Typography variant="subtitle1" fontWeight={700}>
                {row.loanNumber}
              </Typography>
              <Chip
                size="small"
                label={t(`loans:status.${row.status}`, { defaultValue: row.status })}
                color={statusChipColor(row.status)}
                variant="outlined"
              />
            </Stack>

            <Typography variant="body2" color="text.secondary">
              {[row.borrowerName || '—', row.branchName, row.productName].filter(Boolean).join(' · ')}
            </Typography>

            <Grid container spacing={1}>
              <Grid size={{ xs: 6 }}>
                <Typography variant="caption" color="text.secondary">
                  {t('loans:list.columns.principal')}
                </Typography>
                <Typography variant="body2" fontWeight={600}>
                  {formatMoney(row.principal, { paise: 'always' })}
                </Typography>
              </Grid>
              <Grid size={{ xs: 6 }}>
                <Typography variant="caption" color="text.secondary">
                  {t('loans:list.columns.totalOutstanding')}
                </Typography>
                <Typography variant="body2" fontWeight={600}>
                  {formatMoney(row.totalOutstanding, { paise: 'always' })}
                </Typography>
              </Grid>
              <Grid size={{ xs: 6 }}>
                <Typography variant="caption" color="text.secondary">
                  {t('loans:list.columns.disbursedOn')}
                </Typography>
                <Typography variant="body2">{formatDate(row.disbursedOn)}</Typography>
              </Grid>
              <Grid size={{ xs: 6 }}>
                <Typography variant="caption" color="text.secondary">
                  {t('loans:list.columns.dpd')}
                </Typography>
                <Typography variant="body2">{row.dpd}</Typography>
              </Grid>
            </Grid>
          </Stack>
        </CardContent>
      </CardActionArea>
    </Card>
  );
}
