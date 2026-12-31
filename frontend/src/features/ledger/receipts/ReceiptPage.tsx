import { useCallback, useEffect, useRef, useState } from 'react';
import PrintIcon from '@mui/icons-material/Print';
import SmsIcon from '@mui/icons-material/Sms';
import { Alert, Button, LinearProgress, Stack, Typography } from '@mui/material';
import { useTranslation } from 'react-i18next';
import { Link as RouterLink, useNavigate, useParams } from 'react-router';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { formatDate } from '../../../shared/format';
import { useDispatch } from 'react-redux';
import type { AppDispatch } from '../../../app/store';
import { showNotification } from '../../../shared/notifications/notificationsSlice';
import { useCan } from '../../core/auth/useCan';
import { ReversalRequestDialog } from '../reversals/ReversalRequestDialog';
import type { ReversalKind } from '../reversals/reversalsApi';
import { ReceiptCard } from './ReceiptCard';
import { ReceiptMessagesPanel } from './ReceiptMessagesPanel';
import { SendReceiptDialog } from './SendReceiptDialog';
import { receiptsApi, type ReceiptMessageDto, type ReceiptResponse } from './receiptsApi';
import './receiptPrint.css';

export function ReceiptPage() {
  const { id } = useParams<{ id: string }>();
  const { t } = useTranslation(['ledger', 'errors']);
  const navigate = useNavigate();
  const dispatch = useDispatch<AppDispatch>();
  const canRecord = useCan('collection.record');
  const canSendMessage = useCan('collection.receipt.send');

  const [receipt, setReceipt] = useState<ReceiptResponse | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [dialogKind, setDialogKind] = useState<ReversalKind | null>(null);
  const [sendDialogOpen, setSendDialogOpen] = useState(false);
  const [messages, setMessages] = useState<ReceiptMessageDto[]>([]);
  const [messagesLoading, setMessagesLoading] = useState(false);
  const [messagesError, setMessagesError] = useState<string | null>(null);

  // Only the latest messages request may update state (a slow earlier reply is ignored).
  const messagesSeq = useRef(0);
  const loadMessages = useCallback((receiptId: number) => {
    const seq = ++messagesSeq.current;
    setMessagesLoading(true);
    setMessagesError(null);
    receiptsApi
      .listMessages(receiptId)
      .then((rows) => {
        if (seq === messagesSeq.current) setMessages(rows);
      })
      .catch((err) => {
        if (seq === messagesSeq.current) setMessagesError(resolveErrorMessage(toApiError(err), t));
      })
      .finally(() => {
        if (seq === messagesSeq.current) setMessagesLoading(false);
      });
  }, [t]);

  const loadReceipt = useCallback(() => {
    const receiptId = Number(id);
    if (!id || !Number.isFinite(receiptId)) {
      setLoading(false);
      setError(t('errors:NOT_FOUND'));
      return () => {};
    }

    let active = true;
    setLoading(true);
    setError(null);
    receiptsApi
      .getReceipt(receiptId)
      .then((res) => {
        if (!active) return;
        setReceipt(res);
        loadMessages(res.id);
      })
      .catch((err) => {
        if (!active) return;
        setError(resolveErrorMessage(toApiError(err), t));
      })
      .finally(() => {
        if (active) setLoading(false);
      });

    return () => {
      active = false;
      messagesSeq.current++;
    };
  }, [id, loadMessages, t]);

  useEffect(() => {
    return loadReceipt();
  }, [loadReceipt]);

  const reversal = receipt?.reversal ?? null;

  return (
    <Stack spacing={2.5}>
      {loading && <LinearProgress className="no-print" />}
      {error && (
        <Alert severity="error" className="no-print">
          {error}
        </Alert>
      )}
      {receipt ? (
        <>
          {receipt.replayed ? (
            <Alert severity="info" className="no-print" sx={{ maxWidth: 640, mx: 'auto', width: '100%' }}>
              {t('ledger:receipt.replayedNotice')}
            </Alert>
          ) : null}
          {reversal?.pendingRequestId ? (
            <Alert
              severity="warning"
              className="no-print"
              sx={{ maxWidth: 640, mx: 'auto', width: '100%' }}
              action={
                <Button component={RouterLink} to="/app/collection/reversals" size="small" color="inherit">
                  {t('ledger:reversal.viewRequests')}
                </Button>
              }
            >
              {t('ledger:reversal.pendingBanner')}
            </Alert>
          ) : null}
          <Stack
            direction="row"
            spacing={1.5}
            justifyContent="center"
            flexWrap="wrap"
            className="no-print"
          >
            <Button
              variant="contained"
              startIcon={<PrintIcon />}
              onClick={() => window.print()}
            >
              {t('ledger:receipt.print')}
            </Button>
            {canSendMessage && receipt.status === 'POSTED' ? (
              <Button
                variant="outlined"
                startIcon={<SmsIcon />}
                onClick={() => setSendDialogOpen(true)}
                data-testid="send-receipt-button"
              >
                {t('ledger:messages.sendButton')}
              </Button>
            ) : null}
            {canRecord ? (
              <Button
                variant="outlined"
                onClick={() => navigate('/app/collection/receipt')}
              >
                {t('ledger:receipt.recordAnother')}
              </Button>
            ) : null}
            {reversal?.canRequest ? (
              <Button
                variant="outlined"
                color="warning"
                onClick={() => setDialogKind('CORRECTION')}
              >
                {t('ledger:reversal.requestButton')}
              </Button>
            ) : null}
            {reversal?.canReportBounce ? (
              <Button
                variant="outlined"
                color="error"
                onClick={() => setDialogKind('CHEQUE_BOUNCE')}
              >
                {t('ledger:reversal.reportBounceButton')}
              </Button>
            ) : null}
          </Stack>
          {reversal && !reversal.canRequest && !reversal.canReportBounce && !reversal.pendingRequestId && reversal.blockedReason ? (
            <Typography
              variant="body2"
              color="text.secondary"
              align="center"
              className="no-print"
              data-testid="reversal-blocked-hint"
            >
              {t(`ledger:reversal.blocked.${reversal.blockedReason}`, {
                defaultValue: reversal.blockedReason,
                date: reversal.windowEndsOn ? formatDate(reversal.windowEndsOn) : '',
              })}
            </Typography>
          ) : null}
          <ReceiptCard receipt={receipt} />
          <ReceiptMessagesPanel
            messages={messages}
            loading={messagesLoading}
            error={messagesError}
          />
          {sendDialogOpen ? (
            <SendReceiptDialog
              open
              receipt={receipt}
              onClose={() => setSendDialogOpen(false)}
              onSent={(channel) => {
                dispatch(showNotification({
                  message: t('ledger:messages.queuedToast', { channel }),
                  severity: 'success',
                }));
                loadMessages(receipt.id);
              }}
            />
          ) : null}
          {dialogKind ? (
            <ReversalRequestDialog
              open
              receiptId={receipt.id}
              kind={dialogKind}
              windowEndsOn={
                dialogKind === 'CHEQUE_BOUNCE'
                  ? (reversal?.bounceWindowEndsOn ?? null)
                  : (reversal?.windowEndsOn ?? null)
              }
              onClose={() => setDialogKind(null)}
              onSubmitted={() => {
                void loadReceipt();
              }}
            />
          ) : null}
        </>
      ) : null}
    </Stack>
  );
}
