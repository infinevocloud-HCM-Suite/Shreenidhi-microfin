import {
  Button,
  Chip,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableRow,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { formatDate, formatDateTime } from '../../../shared/format';
import type { AssignmentHistoryRow } from './agentAllocationApi';

interface HistoryDialogProps {
  open: boolean;
  loanNumber: string;
  rows: AssignmentHistoryRow[];
  loading: boolean;
  onClose: () => void;
}

export function HistoryDialog({ open, loanNumber, rows, loading, onClose }: HistoryDialogProps) {
  const { t } = useTranslation(['agentAllocation']);

  return (
    <Dialog open={open} onClose={onClose} fullWidth maxWidth="md">
      <DialogTitle>{t('agentAllocation:history.title', { loanNumber })}</DialogTitle>
      <DialogContent>
        {loading ? (
          <Typography variant="body2" color="text.secondary" sx={{ py: 2 }}>
            {t('agentAllocation:history.loading')}
          </Typography>
        ) : rows.length === 0 ? (
          <Typography variant="body2" color="text.secondary" sx={{ py: 2 }}>
            {t('agentAllocation:history.empty')}
          </Typography>
        ) : (
          <TableContainer>
            <Table size="small">
              <TableHead>
                <TableRow>
                  <TableCell>{t('agentAllocation:history.columns.agent')}</TableCell>
                  <TableCell>{t('agentAllocation:history.columns.kind')}</TableCell>
                  <TableCell>{t('agentAllocation:history.columns.start')}</TableCell>
                  <TableCell>{t('agentAllocation:history.columns.end')}</TableCell>
                  <TableCell>{t('agentAllocation:history.columns.assignedBy')}</TableCell>
                  <TableCell>{t('agentAllocation:history.columns.endedBy')}</TableCell>
                  <TableCell>{t('agentAllocation:history.columns.endReason')}</TableCell>
                  <TableCell>{t('agentAllocation:history.columns.notes')}</TableCell>
                </TableRow>
              </TableHead>
              <TableBody>
                {rows.map((r) => (
                  <TableRow key={r.id}>
                    <TableCell>{r.agentName}</TableCell>
                    <TableCell>
                      <Chip
                        size="small"
                        label={
                          r.kind === 'TEMPORARY'
                            ? t('agentAllocation:dialog.temporary')
                            : t('agentAllocation:dialog.permanent')
                        }
                        color={r.kind === 'TEMPORARY' ? 'warning' : 'default'}
                      />
                    </TableCell>
                    <TableCell>{formatDate(r.startDate)}</TableCell>
                    <TableCell>{r.endDate ? formatDate(r.endDate) : t('agentAllocation:history.active')}</TableCell>
                    <TableCell>
                      {r.assignedByName} ({formatDateTime(r.assignedAt)})
                    </TableCell>
                    <TableCell>
                      {r.endedByName ? `${r.endedByName} (${formatDateTime(r.endedAt)})` : '—'}
                    </TableCell>
                    <TableCell>{r.endReason ?? '—'}</TableCell>
                    <TableCell>{r.reason ?? '—'}</TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </TableContainer>
        )}
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose}>{t('agentAllocation:history.close')}</Button>
      </DialogActions>
    </Dialog>
  );
}
