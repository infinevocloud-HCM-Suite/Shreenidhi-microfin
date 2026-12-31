import {
  Alert,
  Card,
  CardContent,
  Chip,
  LinearProgress,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableRow,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { formatDateTime } from '../../../shared/format';
import type { MessageStatus, ReceiptMessageDto } from './receiptsApi';

export interface ReceiptMessagesPanelProps {
  messages: ReceiptMessageDto[];
  loading: boolean;
  error: string | null;
}

function statusColor(status: MessageStatus): 'success' | 'warning' | 'error' {
  if (status === 'SENT') return 'success';
  if (status === 'FAILED') return 'error';
  return 'warning';
}

export function ReceiptMessagesPanel({
  messages,
  loading,
  error,
}: ReceiptMessagesPanelProps) {
  const { t } = useTranslation('ledger');

  return (
    <Card
      variant="outlined"
      className="no-print"
      data-testid="receipt-messages-panel"
      sx={{ maxWidth: 640, mx: 'auto', width: '100%' }}
    >
      <CardContent>
        <Stack spacing={1.5}>
          <Typography variant="subtitle1" fontWeight={600}>
            {t('messages.historyTitle')}
          </Typography>

          {loading ? <LinearProgress data-testid="receipt-messages-loading" /> : null}
          {error ? <Alert severity="error">{error}</Alert> : null}

          {!loading && !error && messages.length === 0 ? (
            <Typography variant="body2" color="text.secondary">
              {t('messages.empty')}
            </Typography>
          ) : null}

          {messages.length > 0 ? (
            <Table size="small" aria-label={t('messages.historyTitle')}>
              <TableHead>
                <TableRow>
                  <TableCell>{t('messages.colChannel')}</TableCell>
                  <TableCell>{t('messages.colRecipient')}</TableCell>
                  <TableCell>{t('messages.colStatus')}</TableCell>
                  <TableCell>{t('messages.colAttempts')}</TableCell>
                  <TableCell>{t('messages.colWhen')}</TableCell>
                </TableRow>
              </TableHead>
              <TableBody>
                {messages.map((msg) => (
                  <TableRow key={msg.id} data-testid={`receipt-message-row-${msg.id}`}>
                    <TableCell>
                      <Chip size="small" label={msg.channel} variant="outlined" />
                    </TableCell>
                    <TableCell>{msg.maskedRecipient}</TableCell>
                    <TableCell>
                      <Stack spacing={0.25} alignItems="flex-start">
                        <Chip size="small" label={msg.status} color={statusColor(msg.status)} />
                        {msg.lastError ? (
                          <Typography variant="caption" color="error">
                            {msg.lastError}
                          </Typography>
                        ) : null}
                      </Stack>
                    </TableCell>
                    <TableCell>{msg.attempts}</TableCell>
                    <TableCell>
                      <Typography variant="caption">
                        {formatDateTime(msg.sentAt ?? msg.sendAfter)}
                      </Typography>
                    </TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          ) : null}
        </Stack>
      </CardContent>
    </Card>
  );
}
