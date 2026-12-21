import {
  Alert,
  Box,
  Divider,
  Drawer,
  LinearProgress,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableRow,
  Typography,
} from '@mui/material';
import { useEffect, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { formatDate, formatMoney } from '../../../shared/format';
import { ReversalKindChip } from './ReversalKindChip';
import { ReversalStatusChip } from './ReversalStatusChip';
import { reversalsApi, type ReversalDetail } from './reversalsApi';

export interface ReversalDetailDrawerProps {
  requestId: number | null;
  onClose: () => void;
}

export function ReversalDetailDrawer({ requestId, onClose }: ReversalDetailDrawerProps) {
  const { t } = useTranslation(['ledger', 'errors']);
  const [detail, setDetail] = useState<ReversalDetail | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (requestId === null) {
      setDetail(null);
      return;
    }
    let active = true;
    setLoading(true);
    setError(null);
    reversalsApi
      .get(requestId)
      .then((res) => {
        if (active) setDetail(res);
      })
      .catch((err) => {
        if (active) setError(resolveErrorMessage(toApiError(err), t));
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    return () => {
      active = false;
    };
  }, [requestId, t]);

  return (
    <Drawer anchor="right" open={requestId !== null} onClose={onClose} PaperProps={{ sx: { width: { xs: '100%', sm: 460 }, p: 3 } }}>
      <Stack spacing={2}>
        <Typography variant="h6" fontWeight={700}>
          {t('ledger:reversal.detailTitle')}
        </Typography>
        {loading && <LinearProgress />}
        {error && <Alert severity="error">{error}</Alert>}
        {detail && (
          <>
            <Stack direction="row" spacing={1} alignItems="center">
              <ReversalKindChip kind={detail.kind} />
              <ReversalStatusChip status={detail.status} />
            </Stack>
            <Box>
              <Typography variant="caption" color="text.secondary">
                {t('ledger:reversal.columns.receipt')}
              </Typography>
              <Typography variant="body1" fontWeight={600}>
                {detail.receiptNumber} · {formatMoney(detail.amount, { paise: 'always' })}
              </Typography>
              <Typography variant="body2" color="text.secondary">
                {detail.loanNumber} · {detail.branchName} · {formatDate(detail.receiptDate)}
              </Typography>
            </Box>
            <Box>
              <Typography variant="caption" color="text.secondary">
                {t('ledger:reversal.columns.reason')}
              </Typography>
              <Typography variant="body2">{detail.reason}</Typography>
            </Box>
            <Divider />
            <Typography variant="subtitle2" fontWeight={600}>
              {t('ledger:reversal.allocationsToUndo')}
            </Typography>
            <Table size="small">
              <TableHead>
                <TableRow>
                  <TableCell>{t('ledger:reversal.allocationKind')}</TableCell>
                  <TableCell>{t('ledger:reversal.allocationTarget')}</TableCell>
                  <TableCell align="right">{t('ledger:reversal.columns.amount')}</TableCell>
                </TableRow>
              </TableHead>
              <TableBody>
                {detail.allocations.map((a, idx) => (
                  <TableRow key={idx}>
                    <TableCell>{a.kind}</TableCell>
                    <TableCell>
                      {a.instalmentSeq !== null
                        ? `#${a.instalmentSeq}${a.dueDate ? ` (${formatDate(a.dueDate)})` : ''}`
                        : a.chargeType ?? '—'}
                    </TableCell>
                    <TableCell align="right">{formatMoney(a.amount, { paise: 'always' })}</TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
            {detail.kind === 'CHEQUE_BOUNCE' && detail.bounceChargeIfApproved !== null && detail.bounceChargeIfApproved > 0 ? (
              <Alert severity="warning">
                {t('ledger:reversal.bounceChargeNotice', {
                  amount: formatMoney(detail.bounceChargeIfApproved, { paise: 'always' }),
                })}
              </Alert>
            ) : null}
          </>
        )}
      </Stack>
    </Drawer>
  );
}
