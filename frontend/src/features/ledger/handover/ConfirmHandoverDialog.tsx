import { useEffect, useMemo, useState } from 'react';
import {
  Alert,
  Button,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  Divider,
  Stack,
  TextField,
  Typography,
  useMediaQuery,
  useTheme,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { useNotify } from '../../../shared/feedback/useNotify';
import { formatMoney } from '../../../shared/format';
import { type AgentTodayRow, useConfirmHandoverMutation } from './handoverApi';

interface ConfirmHandoverDialogProps {
  open: boolean;
  branchId: number;
  agent: AgentTodayRow;
  onClose: () => void;
  onReloadToday: () => void;
}

export function ConfirmHandoverDialog({
  open,
  branchId,
  agent,
  onClose,
  onReloadToday,
}: ConfirmHandoverDialogProps) {
  const { t } = useTranslation(['handover', 'errors']);
  const notify = useNotify();
  const theme = useTheme();
  const fullScreen = useMediaQuery(theme.breakpoints.down('sm'));

  const [confirmHandover, { isLoading: submitting }] = useConfirmHandoverMutation();
  const [expected, setExpected] = useState(agent.expected);
  const [cashHandedInput, setCashHandedInput] = useState('');
  const [remarks, setRemarks] = useState('');
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (open) {
      setExpected(agent.expected);
      const declared = agent.handover?.declaredAmount;
      setCashHandedInput(declared !== null && declared !== undefined ? declared.toFixed(2) : '');
      setRemarks('');
      setError(null);
    }
  }, [open, agent]);

  const parsedHanded = useMemo(() => {
    const trimmed = cashHandedInput.trim();
    if (!trimmed) return null;
    const num = Number(trimmed);
    return Number.isFinite(num) ? num : null;
  }, [cashHandedInput]);

  const shortfallPreview = useMemo(() => {
    if (parsedHanded === null) return null;
    return Number((expected - parsedHanded).toFixed(2));
  }, [expected, parsedHanded]);

  const isShort = shortfallPreview !== null && shortfallPreview > 0;
  const exceeds = shortfallPreview !== null && shortfallPreview < 0;

  async function handleConfirm() {
    setError(null);
    const trimmedHanded = cashHandedInput.trim();
    if (!/^\d+(\.\d{1,2})?$/.test(trimmedHanded) || parsedHanded === null || parsedHanded < 0) {
      setError(t('errors:VALIDATION_FAILED'));
      return;
    }
    if (exceeds) {
      setError(t('handover:confirmDialog.exceedsError'));
      return;
    }
    const trimmedRemarks = remarks.trim();
    if (isShort && (trimmedRemarks.length < 5 || trimmedRemarks.length > 500)) {
      setError(t('handover:confirmDialog.remarksRequiredError'));
      return;
    }

    try {
      await confirmHandover({
        agentUserId: agent.agentUserId,
        branchId,
        expectedAmount: expected.toFixed(2),
        cashHanded: parsedHanded.toFixed(2),
        remarks: trimmedRemarks || null,
      }).unwrap();
      notify.success(t('handover:confirmDialog.success'));
      onClose();
    } catch (err) {
      const apiErr = toApiError(err);
      if (apiErr.code === 'HANDOVER_EXPECTED_CHANGED') {
        const nextExpected = Number(apiErr.properties?.currentExpected);
        if (Number.isFinite(nextExpected)) {
          setExpected(nextExpected);
          setError(
            t('handover:confirmDialog.figuresChanged', {
              amount: formatMoney(nextExpected, { paise: 'always' }),
            }),
          );
        } else {
          setError(resolveErrorMessage(apiErr, t));
        }
        onReloadToday();
      } else {
        setError(resolveErrorMessage(apiErr, t));
      }
    }
  }

  return (
    <Dialog open={open} onClose={onClose} fullWidth maxWidth="xs" fullScreen={fullScreen}>
      <DialogTitle>{t('handover:confirmDialog.title')}</DialogTitle>
      <DialogContent dividers>
        <Stack spacing={2}>
          {error && (
            <Alert severity="error" data-testid="confirm-dialog-error">
              {error}
            </Alert>
          )}

          <Stack spacing={0.75} sx={{ bgcolor: 'action.hover', p: 1.5, borderRadius: 1 }}>
            <Stack direction="row" justifyContent="space-between">
              <Typography variant="body2" color="text.secondary">
                {t('handover:confirmDialog.agent')}
              </Typography>
              <Typography variant="body2" fontWeight={600}>
                {agent.agentName}
              </Typography>
            </Stack>
            <Stack direction="row" justifyContent="space-between">
              <Typography variant="body2" color="text.secondary">
                {t('handover:confirmDialog.declared')}
              </Typography>
              <Typography variant="body2">
                {agent.handover?.declaredAmount !== null &&
                agent.handover?.declaredAmount !== undefined
                  ? formatMoney(agent.handover.declaredAmount, { paise: 'always' })
                  : t('handover:confirmDialog.notDeclared')}
              </Typography>
            </Stack>
            <Divider />
            <Stack direction="row" justifyContent="space-between">
              <Typography variant="subtitle2" fontWeight={700}>
                {t('handover:confirmDialog.expected')}
              </Typography>
              <Typography variant="subtitle2" fontWeight={700} data-testid="confirm-expected-value">
                {formatMoney(expected, { paise: 'always' })}
              </Typography>
            </Stack>
          </Stack>

          <TextField
            label={t('handover:confirmDialog.cashReceivedLabel')}
            type="number"
            value={cashHandedInput}
            onChange={(e) => setCashHandedInput(e.target.value)}
            required
            fullWidth
            autoFocus
            slotProps={{
              htmlInput: {
                min: '0',
                step: '0.01',
                inputMode: 'decimal',
                'data-testid': 'confirm-cash-handed-input',
              },
            }}
          />

          {shortfallPreview !== null && !exceeds && (
            <Alert severity={isShort ? 'warning' : 'success'} data-testid="confirm-shortfall-preview">
              {isShort
                ? t('handover:confirmDialog.shortfallPreview', {
                    amount: formatMoney(shortfallPreview, { paise: 'always' }),
                  })
                : t('handover:confirmDialog.exactPreview')}
            </Alert>
          )}

          {exceeds && <Alert severity="error">{t('handover:confirmDialog.exceedsError')}</Alert>}

          <TextField
            label={t('handover:confirmDialog.remarksLabel')}
            value={remarks}
            onChange={(e) => setRemarks(e.target.value)}
            multiline
            minRows={2}
            fullWidth
            required={isShort}
            helperText={
              isShort
                ? t('handover:confirmDialog.remarksRequiredHelper')
                : t('handover:confirmDialog.remarksOptionalHelper')
            }
            slotProps={{
              htmlInput: {
                maxLength: 500,
                'data-testid': 'confirm-remarks-input',
              },
            }}
          />
        </Stack>
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose} disabled={submitting}>
          {t('handover:confirmDialog.cancel')}
        </Button>
        <Button
          variant="contained"
          disabled={submitting}
          onClick={() => void handleConfirm()}
          data-testid="confirm-submit-btn"
        >
          {submitting ? t('handover:confirmDialog.submitting') : t('handover:confirmDialog.submit')}
        </Button>
      </DialogActions>
    </Dialog>
  );
}
