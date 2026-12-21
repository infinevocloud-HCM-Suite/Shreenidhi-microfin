import { useEffect, useState } from 'react';
import {
  Alert,
  Box,
  Button,
  Chip,
  LinearProgress,
  MenuItem,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableRow,
  TextField,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { useMyBranches } from '../../../shared/filters/useMyBranches';
import { formatMoney } from '../../../shared/format';
import { useCan } from '../../core/auth/useCan';
import { ConfirmHandoverDialog } from './ConfirmHandoverDialog';
import { type AgentTodayRow, useGetTodayAgentsQuery } from './handoverApi';

export function TodayAgentsTable() {
  const { t } = useTranslation(['handover', 'errors']);
  const canConfirmPerm = useCan('cash.handover.confirm');
  const { branches, loading: branchesLoading } = useMyBranches('cash.handover.view', true);
  const [branchId, setBranchId] = useState<number | ''>('');
  const [selectedAgent, setSelectedAgent] = useState<AgentTodayRow | null>(null);

  useEffect(() => {
    if (branches.length > 0 && branchId === '') {
      setBranchId(branches[0].id);
    }
  }, [branches, branchId]);

  const effectiveBranchId = typeof branchId === 'number' ? branchId : null;
  const {
    data: rows = [],
    isFetching,
    error,
    refetch,
  } = useGetTodayAgentsQuery(effectiveBranchId ?? 0, { skip: effectiveBranchId === null });

  return (
    <Stack spacing={2}>
      {branches.length > 0 && (
        <Box>
          <TextField
            select
            size="small"
            label={t('handover:today.branchLabel')}
            value={effectiveBranchId ?? ''}
            onChange={(e) => setBranchId(Number(e.target.value))}
            sx={{ minWidth: 260 }}
            slotProps={{ htmlInput: { 'data-testid': 'today-branch-select' } }}
            data-testid="today-branch-field"
          >
            {branches.map((b) => (
              <MenuItem key={b.id} value={b.id}>
                {`${b.name} (${b.code})`}
              </MenuItem>
            ))}
          </TextField>
        </Box>
      )}

      {(branchesLoading || isFetching) && <LinearProgress />}
      {!branchesLoading && branches.length === 0 && (
        <Alert severity="info">{t('handover:today.noBranch')}</Alert>
      )}
      {error ? <Alert severity="error">{resolveErrorMessage(toApiError(error), t)}</Alert> : null}

      {effectiveBranchId !== null && !isFetching && !error && rows.length === 0 && (
        <Alert severity="info">{t('handover:today.empty')}</Alert>
      )}

      {rows.length > 0 && (
        <Box sx={{ overflowX: 'auto' }}>
          <Table size="small" data-testid="today-agents-table">
            <TableHead>
              <TableRow>
                <TableCell>{t('handover:today.agent')}</TableCell>
                <TableCell align="right">{t('handover:today.opening')}</TableCell>
                <TableCell align="right">{t('handover:today.collected')}</TableCell>
                <TableCell align="right">{t('handover:today.expected')}</TableCell>
                <TableCell align="right">{t('handover:today.declared')}</TableCell>
                <TableCell>{t('handover:today.status')}</TableCell>
                <TableCell align="right">{t('handover:today.actions')}</TableCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {rows.map((row) => (
                <TableRow key={row.agentUserId} data-testid={`today-agent-row-${row.agentUserId}`}>
                  <TableCell>
                    <Stack direction="row" spacing={1} alignItems="center" flexWrap="wrap">
                      <Typography variant="body2" fontWeight={500}>
                        {row.agentName}
                      </Typography>
                      {row.overLimit && (
                        <Chip size="small" color="error" label={t('handover:today.overLimit')} />
                      )}
                    </Stack>
                  </TableCell>
                  <TableCell
                    align="right"
                    sx={{ color: row.openingBalance < 0 ? 'error.main' : 'inherit' }}
                  >
                    {formatMoney(row.openingBalance, { paise: 'always' })}
                  </TableCell>
                  <TableCell align="right">
                    {formatMoney(row.cashCollected, { paise: 'always' })}
                  </TableCell>
                  <TableCell
                    align="right"
                    sx={{ color: row.expected < 0 ? 'error.main' : 'inherit', fontWeight: 600 }}
                  >
                    {formatMoney(row.expected, { paise: 'always' })}
                  </TableCell>
                  <TableCell align="right">
                    {row.handover?.declaredAmount !== null && row.handover?.declaredAmount !== undefined
                      ? formatMoney(row.handover.declaredAmount, { paise: 'always' })
                      : '—'}
                  </TableCell>
                  <TableCell>
                    {row.handover ? (
                      <Stack direction="row" spacing={0.5} alignItems="center">
                        <Chip
                          size="small"
                          color={
                            row.handover.status === 'CONFIRMED'
                              ? 'success'
                              : row.handover.status === 'SHORT'
                                ? 'warning'
                                : 'info'
                          }
                          label={t(`handover:status.${row.handover.status}`)}
                        />
                        {row.handover.status === 'SHORT' && (
                          <Typography variant="caption" color="warning.dark">
                            ({formatMoney(row.handover.shortfall, { paise: 'always' })})
                          </Typography>
                        )}
                      </Stack>
                    ) : (
                      <Chip size="small" variant="outlined" label={t('handover:status.NONE')} />
                    )}
                  </TableCell>
                  <TableCell align="right">
                    {canConfirmPerm && row.canConfirm && (
                      <Button
                        size="small"
                        variant="contained"
                        onClick={() => setSelectedAgent(row)}
                        data-testid={`confirm-btn-${row.agentUserId}`}
                      >
                        {t('handover:today.confirm')}
                      </Button>
                    )}
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </Box>
      )}

      {selectedAgent && effectiveBranchId !== null && (
        <ConfirmHandoverDialog
          open={Boolean(selectedAgent)}
          branchId={effectiveBranchId}
          agent={selectedAgent}
          onClose={() => setSelectedAgent(null)}
          onReloadToday={() => void refetch()}
        />
      )}
    </Stack>
  );
}
