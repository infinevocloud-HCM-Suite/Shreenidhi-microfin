import {
  Alert,
  Button,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  Stack,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';

interface ConfirmLocationDialogProps {
  open: boolean;
  title: string;
  message: string;
  warning?: string | null;
  confirmLabel: string;
  confirmColor?: 'error' | 'primary' | 'warning';
  busy?: boolean;
  onCancel: () => void;
  onConfirm: () => void;
}

export function ConfirmLocationDialog({
  open,
  title,
  message,
  warning,
  confirmLabel,
  confirmColor = 'error',
  busy = false,
  onCancel,
  onConfirm,
}: ConfirmLocationDialogProps) {
  const { t } = useTranslation(['locations']);

  return (
    <Dialog open={open} onClose={busy ? undefined : onCancel} maxWidth="xs" fullWidth>
      <DialogTitle>{title}</DialogTitle>
      <DialogContent>
        <Stack spacing={1.5} sx={{ mt: 0.5 }}>
          {warning && <Alert severity="warning">{warning}</Alert>}
          <Typography variant="body2">{message}</Typography>
        </Stack>
      </DialogContent>
      <DialogActions>
        <Button onClick={onCancel} disabled={busy}>
          {t('locations:actions.cancel')}
        </Button>
        <Button variant="contained" color={confirmColor} onClick={onConfirm} disabled={busy}>
          {confirmLabel}
        </Button>
      </DialogActions>
    </Dialog>
  );
}
