import CloseIcon from '@mui/icons-material/Close';
import DeleteOutlineIcon from '@mui/icons-material/DeleteOutline';
import ReplayIcon from '@mui/icons-material/Replay';
import SyncIcon from '@mui/icons-material/Sync';
import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  Chip,
  Divider,
  Drawer,
  IconButton,
  Stack,
  Typography,
  useMediaQuery,
  useTheme,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { useConfirm } from '../../../shared/feedback/useConfirm';
import { formatDateTime, formatMoney } from '../../../shared/format';
import type { QueuedReceiptItem, QueuedReceiptStatus } from './offline/types';

interface OfflineQueueDrawerProps {
  open: boolean;
  isOnline: boolean;
  syncing: boolean;
  items: QueuedReceiptItem[];
  onClose: () => void;
  onSyncNow: () => void;
  onRetry: (item: QueuedReceiptItem) => void;
  onDiscard: (id: string) => void;
  onClearSynced: () => void;
}

function queueChipColor(status: QueuedReceiptStatus): 'warning' | 'info' | 'success' | 'error' {
  if (status === 'SYNCED') return 'success';
  if (status === 'FAILED') return 'error';
  if (status === 'SYNCING') return 'info';
  return 'warning';
}

export function OfflineQueueDrawer({
  open,
  isOnline,
  syncing,
  items,
  onClose,
  onSyncNow,
  onRetry,
  onDiscard,
  onClearSynced,
}: OfflineQueueDrawerProps) {
  const { t } = useTranslation(['collection']);
  const theme = useTheme();
  const isPhone = useMediaQuery(theme.breakpoints.down('md'));
  const confirm = useConfirm();

  const hasPending = items.some((i) => i.status === 'PENDING' || i.status === 'SYNCING');
  const hasSynced = items.some((i) => i.status === 'SYNCED');

  const handleDiscard = async (item: QueuedReceiptItem) => {
    const { confirmed } = await confirm({
      title: t('collection:offline.discardConfirmTitle'),
      message: t('collection:offline.discardConfirmMessage', {
        loanNumber: item.loanNumber,
        amount: formatMoney(item.payload.amount),
      }),
      confirmLabel: t('collection:offline.discard'),
      destructive: true,
    });
    if (confirmed) {
      onDiscard(item.id);
    }
  };

  return (
    <Drawer
      anchor={isPhone ? 'bottom' : 'right'}
      open={open}
      onClose={onClose}
      data-testid="offline-queue-drawer"
      PaperProps={{
        sx: isPhone
          ? { maxHeight: '85vh', borderTopLeftRadius: 12, borderTopRightRadius: 12 }
          : { width: 420, maxWidth: '100vw' },
      }}
    >
      <Box sx={{ p: 2 }}>
        <Stack direction="row" justifyContent="space-between" alignItems="center" mb={1.5}>
          <Typography variant="h6" fontWeight={700}>
            {t('collection:offline.drawerTitle')}
          </Typography>
          <IconButton aria-label={t('collection:actions.close')} onClick={onClose}>
            <CloseIcon />
          </IconButton>
        </Stack>

        <Stack direction="row" spacing={1} mb={2} flexWrap="wrap" useFlexGap>
          {isOnline && hasPending ? (
            <Button
              variant="contained"
              size="small"
              startIcon={<SyncIcon />}
              disabled={syncing}
              onClick={onSyncNow}
              data-testid="drawer-sync-now-btn"
              sx={{ minHeight: 44 }}
            >
              {syncing ? t('collection:offline.syncing') : t('collection:offline.syncNow')}
            </Button>
          ) : null}
          {hasSynced ? (
            <Button
              variant="outlined"
              size="small"
              onClick={onClearSynced}
              data-testid="drawer-clear-synced-btn"
              sx={{ minHeight: 44 }}
            >
              {t('collection:offline.clearSynced')}
            </Button>
          ) : null}
        </Stack>

        <Divider sx={{ mb: 2 }} />

        {items.length === 0 ? (
          <Alert severity="info">{t('collection:offline.emptyQueue')}</Alert>
        ) : (
          <Stack spacing={1.5}>
            {items.map((item) => (
              <Card key={item.id} variant="outlined" data-testid={`queue-item-${item.id}`}>
                <CardContent sx={{ '&:last-child': { pb: 1.5 } }}>
                  <Stack spacing={1}>
                    <Stack direction="row" justifyContent="space-between" alignItems="flex-start">
                      <Box>
                        <Typography variant="subtitle2" fontWeight={700}>
                          {item.loanNumber}
                        </Typography>
                        {item.borrowerName ? (
                          <Typography variant="caption" color="text.secondary" display="block">
                            {item.borrowerName}
                          </Typography>
                        ) : null}
                      </Box>
                      <Chip
                        size="small"
                        color={queueChipColor(item.status)}
                        label={t(`collection:offline.status.${item.status}`, {
                          defaultValue: item.status,
                        })}
                      />
                    </Stack>

                    <Stack direction="row" justifyContent="space-between" alignItems="baseline">
                      <Typography variant="body1" fontWeight={700}>
                        {formatMoney(item.payload.amount)}
                      </Typography>
                      <Typography variant="caption" color="text.secondary">
                        {item.payload.mode}
                        {item.payload.reference ? ` · ${item.payload.reference}` : ''}
                      </Typography>
                    </Stack>

                    <Typography variant="caption" color="text.secondary">
                      {t('collection:offline.queuedAt', { time: formatDateTime(item.createdAt) })}
                    </Typography>

                    {item.status === 'SYNCED' && item.syncedReceipt ? (
                      <Alert severity="success" sx={{ py: 0.5 }}>
                        {t('collection:offline.syncedReceipt', {
                          receiptNumber: item.syncedReceipt.receiptNumber,
                        })}
                      </Alert>
                    ) : null}

                    {item.status === 'FAILED' && item.lastError ? (
                      <Alert severity="error" sx={{ py: 0.5 }}>
                        {item.lastError.detail || item.lastError.code}
                      </Alert>
                    ) : null}

                    {item.status === 'SYNCED' ? (
                      <Stack direction="row" spacing={1}>
                        <Button
                          size="small"
                          variant="outlined"
                          startIcon={<DeleteOutlineIcon />}
                          onClick={() => onDiscard(item.id)}
                          data-testid={`queue-clear-${item.id}`}
                          sx={{ minHeight: 44 }}
                        >
                          {t('collection:offline.clear')}
                        </Button>
                      </Stack>
                    ) : null}

                    {item.status === 'FAILED' || item.status === 'PENDING' ? (
                      <Stack direction="row" spacing={1}>
                        {item.status === 'FAILED' ? (
                          <Button
                            size="small"
                            variant="outlined"
                            startIcon={<ReplayIcon />}
                            onClick={() => onRetry(item)}
                            data-testid={`queue-retry-${item.id}`}
                            sx={{ minHeight: 44 }}
                          >
                            {t('collection:offline.retry')}
                          </Button>
                        ) : null}
                        <Button
                          size="small"
                          color="error"
                          variant="outlined"
                          startIcon={<DeleteOutlineIcon />}
                          onClick={() => void handleDiscard(item)}
                          data-testid={`queue-discard-${item.id}`}
                          sx={{ minHeight: 44 }}
                        >
                          {t('collection:offline.discard')}
                        </Button>
                      </Stack>
                    ) : null}
                  </Stack>
                </CardContent>
              </Card>
            ))}
          </Stack>
        )}
      </Box>
    </Drawer>
  );
}
