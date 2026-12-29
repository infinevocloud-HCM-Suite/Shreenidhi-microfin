import CloudOffIcon from '@mui/icons-material/CloudOff';
import CloudQueueIcon from '@mui/icons-material/CloudQueue';
import SyncIcon from '@mui/icons-material/Sync';
import { Alert, Button, Stack, Typography } from '@mui/material';
import { useTranslation } from 'react-i18next';
import { formatMoney } from '../../../shared/format';

interface OfflineQueueBannerProps {
  isOnline: boolean;
  storageAvailable: boolean;
  pendingCount: number;
  failedCount: number;
  syncedCount: number;
  pendingTotalAmount: number;
  syncing: boolean;
  hasAnyItems: boolean;
  onSyncNow: () => void;
  onOpenDrawer: () => void;
}

export function OfflineQueueBanner({
  isOnline,
  storageAvailable,
  pendingCount,
  failedCount,
  syncedCount,
  pendingTotalAmount,
  syncing,
  hasAnyItems,
  onSyncNow,
  onOpenDrawer,
}: OfflineQueueBannerProps) {
  const { t } = useTranslation(['collection']);

  if (!storageAvailable) {
    return (
      <Alert severity="warning" data-testid="offline-storage-warning">
        {t('collection:offline.storageUnavailable')}
      </Alert>
    );
  }

  if (isOnline && !hasAnyItems) {
    return null;
  }

  const severity = failedCount > 0 ? 'error' : !isOnline ? 'warning' : 'info';

  return (
    <Alert
      severity={severity}
      icon={!isOnline ? <CloudOffIcon /> : <CloudQueueIcon />}
      data-testid="offline-queue-banner"
      action={
        <Stack direction="row" spacing={1} alignItems="center" flexWrap="wrap" useFlexGap>
          {isOnline && pendingCount > 0 ? (
            <Button
              color="inherit"
              size="small"
              startIcon={<SyncIcon />}
              disabled={syncing}
              onClick={onSyncNow}
              data-testid="offline-sync-now-btn"
              sx={{ minHeight: 44 }}
            >
              {syncing ? t('collection:offline.syncing') : t('collection:offline.syncNow')}
            </Button>
          ) : null}
          {hasAnyItems ? (
            <Button
              color="inherit"
              size="small"
              variant="outlined"
              onClick={onOpenDrawer}
              data-testid="offline-view-queue-btn"
              sx={{ minHeight: 44 }}
            >
              {t('collection:offline.viewQueue')}
            </Button>
          ) : null}
        </Stack>
      }
    >
      <Stack spacing={0.25}>
        <Typography variant="body2" fontWeight={600}>
          {!isOnline
            ? t('collection:offline.offlineTitle')
            : syncing
              ? t('collection:offline.syncing')
              : t('collection:offline.queueTitle')}
        </Typography>
        <Typography variant="caption">
          {t('collection:offline.summaryLine', {
            pending: pendingCount,
            amount: formatMoney(pendingTotalAmount),
            failed: failedCount,
            synced: syncedCount,
          })}
        </Typography>
      </Stack>
    </Alert>
  );
}
