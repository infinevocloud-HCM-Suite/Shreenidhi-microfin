import ContentCopyIcon from '@mui/icons-material/ContentCopy';
import {
  Box,
  Button,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  Stack,
  Typography,
} from '@mui/material';
import { useState } from 'react';
import { useTranslation } from 'react-i18next';

export interface TemporaryPasswordDialogProps {
  open: boolean;
  displayName: string;
  temporaryPassword: string | null;
  onClose: () => void;
}

export function TemporaryPasswordDialog({
  open,
  displayName,
  temporaryPassword,
  onClose,
}: TemporaryPasswordDialogProps) {
  const { t } = useTranslation(['users', 'common']);
  const [copied, setCopied] = useState(false);

  async function handleCopy() {
    if (!temporaryPassword) return;
    if (typeof navigator !== 'undefined' && navigator.clipboard) {
      await navigator.clipboard.writeText(temporaryPassword);
    }
    setCopied(true);
  }

  function handleDialogClose() {
    setCopied(false);
    onClose();
  }

  return (
    <Dialog open={open} onClose={handleDialogClose} maxWidth="xs" fullWidth>
      <DialogTitle>{t('users:tempPassword.title')}</DialogTitle>
      <DialogContent>
        <Stack spacing={2}>
          <Typography variant="body2">
            {t('users:tempPassword.message', { name: displayName })}
          </Typography>
          <Box
            data-testid="temporary-password-value"
            sx={{
              p: 1.5,
              borderRadius: 1,
              bgcolor: 'grey.100',
              fontFamily: 'monospace',
              fontSize: '1.1rem',
              fontWeight: 600,
              letterSpacing: 1,
              textAlign: 'center',
              userSelect: 'all',
            }}
          >
            {temporaryPassword ?? ''}
          </Box>
        </Stack>
      </DialogContent>
      <DialogActions>
        <Button startIcon={<ContentCopyIcon />} onClick={handleCopy}>
          {copied ? t('users:tempPassword.copied') : t('users:tempPassword.copy')}
        </Button>
        <Button variant="contained" onClick={handleDialogClose}>
          {t('common:close')}
        </Button>
      </DialogActions>
    </Dialog>
  );
}

