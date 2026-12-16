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
  return (
    <Dialog open={open} onClose={onClose} fullWidth maxWidth="md">
      <DialogTitle>Assignment history — {loanNumber}</DialogTitle>
      <DialogContent>
        {loading ? (
          <Typography variant="body2" color="text.secondary" sx={{ py: 2 }}>
            Loading history...
          </Typography>
        ) : rows.length === 0 ? (
          <Typography variant="body2" color="text.secondary" sx={{ py: 2 }}>
            No assignment history for this loan.
          </Typography>
        ) : (
          <TableContainer>
            <Table size="small">
              <TableHead>
                <TableRow>
                  <TableCell>Agent</TableCell>
                  <TableCell>Kind</TableCell>
                  <TableCell>Start</TableCell>
                  <TableCell>End</TableCell>
                  <TableCell>Assigned by</TableCell>
                  <TableCell>Ended by</TableCell>
                  <TableCell>End reason</TableCell>
                  <TableCell>Notes</TableCell>
                </TableRow>
              </TableHead>
              <TableBody>
                {rows.map((r) => (
                  <TableRow key={r.id}>
                    <TableCell>{r.agentName}</TableCell>
                    <TableCell>
                      <Chip
                        size="small"
                        label={r.kind === 'TEMPORARY' ? 'Temporary' : 'Permanent'}
                        color={r.kind === 'TEMPORARY' ? 'warning' : 'default'}
                      />
                    </TableCell>
                    <TableCell>{formatDate(r.startDate)}</TableCell>
                    <TableCell>{r.endDate ? formatDate(r.endDate) : 'Active'}</TableCell>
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
        <Button onClick={onClose}>Close</Button>
      </DialogActions>
    </Dialog>
  );
}
