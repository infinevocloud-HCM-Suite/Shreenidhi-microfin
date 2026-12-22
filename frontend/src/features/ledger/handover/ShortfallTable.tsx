import {
  Alert,
  Box,
  LinearProgress,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableRow,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { formatDate, formatMoney } from '../../../shared/format';
import { useGetShortfallsQuery } from './handoverApi';

export function ShortfallTable() {
  const { t } = useTranslation(['handover', 'errors']);
  const { data: rows = [], isLoading, error } = useGetShortfallsQuery(undefined);

  return (
    <Stack spacing={2}>
      {isLoading && <LinearProgress />}
      {error ? <Alert severity="error">{resolveErrorMessage(toApiError(error), t)}</Alert> : null}
      {!isLoading && !error && rows.length === 0 && (
        <Alert severity="info">{t('handover:shortfalls.empty')}</Alert>
      )}
      {rows.length > 0 && (
        <Box sx={{ overflowX: 'auto' }}>
          <Table size="small" data-testid="shortfalls-table">
            <TableHead>
              <TableRow>
                <TableCell>{t('handover:shortfalls.agent')}</TableCell>
                <TableCell>{t('handover:shortfalls.branch')}</TableCell>
                <TableCell>{t('handover:shortfalls.date')}</TableCell>
                <TableCell align="right">{t('handover:shortfalls.expected')}</TableCell>
                <TableCell align="right">{t('handover:shortfalls.handed')}</TableCell>
                <TableCell align="right">{t('handover:shortfalls.shortfall')}</TableCell>
                <TableCell align="right">{t('handover:shortfalls.cashInHandToday')}</TableCell>
                <TableCell align="right">{t('handover:shortfalls.daysSince')}</TableCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {rows.map((row) => (
                <TableRow key={row.id} data-testid={`shortfall-row-${row.agentUserId}`}>
                  <TableCell>
                    <Typography variant="body2" fontWeight={500}>
                      {row.agentName}
                    </Typography>
                  </TableCell>
                  <TableCell>{row.branchName}</TableCell>
                  <TableCell>{formatDate(row.handoverDate)}</TableCell>
                  <TableCell align="right">
                    {formatMoney(row.expected, { paise: 'always' })}
                  </TableCell>
                  <TableCell align="right">
                    {formatMoney(row.cashHanded, { paise: 'always' })}
                  </TableCell>
                  <TableCell align="right" sx={{ color: 'warning.dark', fontWeight: 700 }}>
                    {formatMoney(row.shortfall, { paise: 'always' })}
                  </TableCell>
                  <TableCell align="right">
                    {formatMoney(row.cashInHandToday, { paise: 'always' })}
                  </TableCell>
                  <TableCell align="right">{row.daysSince}</TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </Box>
      )}
    </Stack>
  );
}
