import { useMemo, useState } from 'react';
import {
  Alert,
  Box,
  Button,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  FormControl,
  FormControlLabel,
  FormLabel,
  MenuItem,
  Radio,
  RadioGroup,
  Select,
  Stack,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { formatDate, formatMoney } from '../../../shared/format';
import {
  receiptsApi,
  type MessageChannel,
  type ReceiptResponse,
} from './receiptsApi';

export interface SendReceiptDialogProps {
  open: boolean;
  receipt: ReceiptResponse;
  onClose: () => void;
  onSent: (channel: MessageChannel) => void;
}

export function SendReceiptDialog({
  open,
  receipt,
  onClose,
  onSent,
}: SendReceiptDialogProps) {
  const { t, i18n } = useTranslation(['ledger', 'errors']);
  const [channel, setChannel] = useState<MessageChannel>('WHATSAPP');
  const [language, setLanguage] = useState<'en' | 'kn'>(i18n.language === 'kn' ? 'kn' : 'en');
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const previewText = useMemo(() => {
    const amount = formatMoney(receipt.amount, { paise: 'always' });
    const balance = formatMoney(receipt.outstandingAfter, { paise: 'always' });
    const date = formatDate(receipt.receiptDate);
    if (language === 'kn') {
      const note = receipt.foreclosure ? ' ಸಾಲ ತೀರುವಳಿ ಪೂರ್ಣ.' : '';
      return `ಶ್ರೀನಿಧಿ ಮೈಕ್ರೋಫೈನಾನ್ಸ್ (${receipt.branchName}): ರಶೀದಿ ${receipt.receiptNumber} | ${amount} (${receipt.modeLabel || receipt.mode}) | ದಿನಾಂಕ ${date} | ಸಾಲ ${receipt.loanNumber} | ಬಾಕಿ ${balance}.${note}`;
    }
    const note = receipt.foreclosure ? ' Loan settled.' : '';
    return `Shreenidhi Finance (${receipt.branchName}): Receipt ${receipt.receiptNumber} | ${amount} (${receipt.modeLabel || receipt.mode}) on ${date} | Loan ${receipt.loanNumber} | Balance ${balance}.${note}`;
  }, [language, receipt]);

  const handleSend = async () => {
    setSubmitting(true);
    setError(null);
    try {
      await receiptsApi.sendMessage(receipt.id, { channel, language });
      onSent(channel);
      onClose();
    } catch (err) {
      setError(resolveErrorMessage(toApiError(err), t));
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <Dialog open={open} onClose={submitting ? undefined : onClose} fullWidth maxWidth="sm">
      <DialogTitle>{t('ledger:messages.dialogTitle')}</DialogTitle>
      <DialogContent>
        <Stack spacing={2} sx={{ pt: 1 }}>
          {error ? (
            <Alert severity="error" data-testid="send-receipt-error">
              {error}
            </Alert>
          ) : null}

          <FormControl>
            <FormLabel id="receipt-message-channel-label">
              {t('ledger:messages.channelLabel')}
            </FormLabel>
            <RadioGroup
              row
              aria-labelledby="receipt-message-channel-label"
              value={channel}
              onChange={(e) => setChannel(e.target.value as MessageChannel)}
            >
              <FormControlLabel
                value="WHATSAPP"
                control={<Radio />}
                label={t('ledger:messages.channelWhatsapp')}
              />
              <FormControlLabel
                value="SMS"
                control={<Radio />}
                label={t('ledger:messages.channelSms')}
              />
            </RadioGroup>
          </FormControl>

          <FormControl size="small" fullWidth>
            <FormLabel id="receipt-message-language-label" sx={{ mb: 0.5 }}>
              {t('ledger:messages.languageLabel')}
            </FormLabel>
            <Select
              labelId="receipt-message-language-label"
              value={language}
              onChange={(e) => setLanguage(e.target.value as 'en' | 'kn')}
            >
              <MenuItem value="en">{t('ledger:messages.languageEn')}</MenuItem>
              <MenuItem value="kn">{t('ledger:messages.languageKn')}</MenuItem>
            </Select>
          </FormControl>

          <Box
            sx={{
              p: 1.5,
              borderRadius: 1,
              bgcolor: 'action.hover',
              border: '1px solid',
              borderColor: 'divider',
            }}
          >
            <Typography variant="caption" color="text.secondary" display="block" gutterBottom>
              {t('ledger:messages.previewLabel')}
            </Typography>
            <Typography variant="body2" data-testid="send-receipt-preview">
              {previewText}
            </Typography>
          </Box>
        </Stack>
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose} disabled={submitting}>
          {t('ledger:messages.cancel')}
        </Button>
        <Button
          variant="contained"
          onClick={() => void handleSend()}
          disabled={submitting}
          data-testid="send-receipt-submit"
        >
          {submitting ? t('ledger:messages.sending') : t('ledger:messages.send')}
        </Button>
      </DialogActions>
    </Dialog>
  );
}
