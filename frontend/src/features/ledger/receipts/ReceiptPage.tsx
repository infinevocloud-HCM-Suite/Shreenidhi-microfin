import { useEffect, useState } from 'react';
import PrintIcon from '@mui/icons-material/Print';
import { Alert, Button, LinearProgress, Stack } from '@mui/material';
import { useTranslation } from 'react-i18next';
import { useNavigate, useParams } from 'react-router';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { useCan } from '../../core/auth/useCan';
import { ReceiptCard } from './ReceiptCard';
import { receiptsApi, type ReceiptResponse } from './receiptsApi';
import './receiptPrint.css';

export function ReceiptPage() {
  const { id } = useParams<{ id: string }>();
  const { t } = useTranslation(['ledger', 'errors']);
  const navigate = useNavigate();
  const canRecord = useCan('collection.record');

  const [receipt, setReceipt] = useState<ReceiptResponse | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    const receiptId = Number(id);
    if (!id || !Number.isFinite(receiptId)) {
      setLoading(false);
      setError(t('errors:NOT_FOUND'));
      return;
    }

    let active = true;
    setLoading(true);
    setError(null);
    receiptsApi
      .getReceipt(receiptId)
      .then((res) => {
        if (!active) return;
        setReceipt(res);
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
    };
  }, [id, t]);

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
          <Stack
            direction="row"
            spacing={1.5}
            justifyContent="center"
            className="no-print"
          >
            <Button
              variant="contained"
              startIcon={<PrintIcon />}
              onClick={() => window.print()}
            >
              {t('ledger:receipt.print')}
            </Button>
            {canRecord ? (
              <Button
                variant="outlined"
                onClick={() => navigate('/app/collection/receipt')}
              >
                {t('ledger:receipt.recordAnother')}
              </Button>
            ) : null}
          </Stack>
          <ReceiptCard receipt={receipt} />
        </>
      ) : null}
    </Stack>
  );
}
