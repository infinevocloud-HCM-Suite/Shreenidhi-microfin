import { useCallback, useRef, useState, type ReactNode } from 'react';
import {
  Button,
  Dialog,
  DialogActions,
  DialogContent,
  DialogContentText,
  DialogTitle,
  TextField,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { ConfirmGuard, type ActiveConfirm } from './confirmGuard';
import { ConfirmContext, type ConfirmFn, type ConfirmResult } from './feedbackContext';

export function ConfirmProvider({ children }: { children: ReactNode }) {
  const { t } = useTranslation(['shared', 'common']);
  const [active, setActive] = useState<ActiveConfirm | null>(null);
  const [reasonText, setReasonText] = useState('');
  const guardRef = useRef(new ConfirmGuard());

  const confirm = useCallback<ConfirmFn>((options) => {
    // Clear only when this call actually opens; a rejected second call must not wipe the open dialog's reason.
    return guardRef.current.open(options, (next) => {
      if (next) setReasonText('');
      setActive(next);
    });
  }, []);

  function closeWith(result: ConfirmResult) {
    setReasonText('');
    guardRef.current.close(result, setActive);
  }

  function handleAccept() {
    if (!active) return;
    if (active.options.reason) {
      const trimmed = reasonText.trim();
      if (active.options.reason.required && trimmed.length === 0) {
        return;
      }
      closeWith({ confirmed: true, reason: trimmed });
    } else {
      closeWith({ confirmed: true });
    }
  }

  const reasonRequired = Boolean(active?.options.reason?.required);
  const reasonMissing = reasonRequired && reasonText.trim().length === 0;
  const maxLength = active?.options.reason?.maxLength ?? 500;

  return (
    <ConfirmContext.Provider value={confirm}>
      {children}
      <Dialog
        open={Boolean(active)}
        onClose={() => closeWith({ confirmed: false })}
        maxWidth="xs"
        fullWidth
      >
        <DialogTitle>{active?.options.title}</DialogTitle>
        <DialogContent>
          <DialogContentText>{active?.options.message}</DialogContentText>
          {active?.options.reason ? (
            <TextField
              autoFocus
              fullWidth
              multiline
              minRows={2}
              margin="normal"
              label={active.options.reason.label || t('shared:confirm.reasonLabel')}
              value={reasonText}
              onChange={(e) => setReasonText(e.target.value)}
              slotProps={{ htmlInput: { maxLength } }}
              required={reasonRequired}
              helperText={reasonRequired && reasonMissing ? t('shared:confirm.reasonRequired') : undefined}
            />
          ) : null}
        </DialogContent>
        <DialogActions>
          <Button onClick={() => closeWith({ confirmed: false })}>
            {active?.options.cancelLabel ?? t('shared:confirm.cancel')}
          </Button>
          <Button
            variant="contained"
            color={active?.options.destructive ? 'error' : 'primary'}
            disabled={reasonMissing}
            onClick={handleAccept}
          >
            {active?.options.confirmLabel ?? t('shared:confirm.confirm')}
          </Button>
        </DialogActions>
      </Dialog>
    </ConfirmContext.Provider>
  );
}
