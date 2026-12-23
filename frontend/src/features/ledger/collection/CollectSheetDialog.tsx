import { useEffect, useState } from 'react';
import CloseIcon from '@mui/icons-material/Close';
import {
  Box,
  Button,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  IconButton,
  Stack,
  Typography,
  useMediaQuery,
  useTheme,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { useCan } from '../../core/auth/useCan';
import { ReceiptCard } from '../receipts/ReceiptCard';
import { type CollectorOption, RecordReceiptForm } from '../receipts/RecordReceiptForm';
import type { ReceiptResponse } from '../receipts/receiptsApi';
import { useDues } from '../receipts/useDues';
import { collectionApi, type DueLoanRow } from './collectionApi';

interface CollectSheetDialogProps {
  row: DueLoanRow | null;
  isOwnScope: boolean;
  onClose: () => void;
  onSuccess: (receipt: ReceiptResponse) => void;
}

export function CollectSheetDialog({
  row,
  isOwnScope,
  onClose,
  onSuccess,
}: CollectSheetDialogProps) {
  const { t } = useTranslation(['collection', 'errors']);
  const theme = useTheme();
  const fullScreen = useMediaQuery(theme.breakpoints.down('md'));
  const canRecordForOther = useCan('collection.record_for_other');

  const [preview, setPreview] = useState<{ amount?: number; asOf?: string; emiOnly: boolean }>({
    emiOnly: false,
  });
  const [collectors, setCollectors] = useState<CollectorOption[]>([]);
  const [createdReceipt, setCreatedReceipt] = useState<ReceiptResponse | null>(null);

  const duesResult = useDues({
    loanId: row && !createdReceipt ? row.loanId : null,
    amount: preview.amount,
    asOf: preview.asOf,
    emiOnly: preview.emiOnly,
  });

  useEffect(() => {
    setPreview({ emiOnly: false });
    setCreatedReceipt(null);
  }, [row?.loanId]);

  useEffect(() => {
    if (!row || !canRecordForOther || isOwnScope) {
      setCollectors([]);
      return;
    }
    let active = true;
    collectionApi
      .listCollectors(row.branchId)
      .then((list) => {
        if (active) setCollectors(list);
      })
      .catch(() => {
        if (active) setCollectors([]);
      });
    return () => {
      active = false;
    };
  }, [row, canRecordForOther, isOwnScope]);

  const duesErrorMessage = duesResult.error
    ? resolveErrorMessage(duesResult.error, t)
    : null;

  return (
    <Dialog
      open={Boolean(row)}
      onClose={onClose}
      fullScreen={fullScreen}
      fullWidth
      maxWidth="md"
      data-testid="collect-sheet-dialog"
    >
      <DialogTitle>
        <Stack direction="row" justifyContent="space-between" alignItems="center">
          <Box>
            <Typography variant="h6">
              {row ? t('collection:dialogs.collectTitle', { loanNumber: row.loanNumber }) : ''}
            </Typography>
            {row?.borrowerName ? (
              <Typography variant="body2" color="text.secondary">
                {row.borrowerName}
              </Typography>
            ) : null}
          </Box>
          <IconButton aria-label={t('collection:actions.close')} onClick={onClose}>
            <CloseIcon />
          </IconButton>
        </Stack>
      </DialogTitle>
      <DialogContent dividers>
        {row ? (
          createdReceipt ? (
            <ReceiptCard receipt={createdReceipt} />
          ) : (
            <RecordReceiptForm
              loanId={row.loanId}
              branchId={row.branchId}
              dues={duesResult.dues}
              duesLoading={duesResult.loading}
              duesErrorMessage={duesErrorMessage}
              onPreviewChange={setPreview}
              collectors={canRecordForOther ? collectors : undefined}
              onSuccess={(receipt) => {
                setCreatedReceipt(receipt);
                onSuccess(receipt);
              }}
            />
          )
        ) : null}
      </DialogContent>
      {createdReceipt ? (
        <DialogActions>
          <Button variant="contained" onClick={onClose}>
            {t('collection:actions.done')}
          </Button>
        </DialogActions>
      ) : null}
    </Dialog>
  );
}

