import { useCallback, useEffect, useState } from 'react';
import {
  Alert,
  Box,
  Button,
  Chip,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  FormControl,
  FormControlLabel,
  InputLabel,
  MenuItem,
  Paper,
  Select,
  Stack,
  Switch,
  TextField,
  Typography,
} from '@mui/material';
import DeleteOutlineIcon from '@mui/icons-material/DeleteOutline';
import VisibilityIcon from '@mui/icons-material/Visibility';
import { useTranslation } from 'react-i18next';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { FileUploadField, type FileFieldValue } from '../../../shared/files/FileUploadField';
import { useDocumentPreview } from '../../../shared/files/useDocumentPreview';
import { formatDateTime } from '../../../shared/format';
import { useNotify } from '../../../shared/feedback/useNotify';
import { Can } from '../../core/auth/Can';
import { useCan } from '../../core/auth/useCan';
import {
  CUSTOMER_FILE_TYPES,
  customersApi,
  type CustomerFileResponse,
} from './customersApi';

interface Props {
  customerId: number;
  initialFiles: CustomerFileResponse[];
}

export function CustomerFilesPanel({ customerId, initialFiles }: Props) {
  const { t } = useTranslation(['customers', 'errors']);
  const notify = useNotify();
  const openPreview = useDocumentPreview();
  const canEdit = useCan('customer.edit');

  const [files, setFiles] = useState<CustomerFileResponse[]>(initialFiles);
  const [includeRemoved, setIncludeRemoved] = useState(false);
  const [fileType, setFileType] = useState<string>('PHOTO');
  const [pendingFile, setPendingFile] = useState<FileFieldValue>(null);
  const [uploading, setUploading] = useState(false);
  const [uploadError, setUploadError] = useState<string | null>(null);

  const [removingFile, setRemovingFile] = useState<CustomerFileResponse | null>(null);
  const [removeReason, setRemoveReason] = useState('');
  const [removeError, setRemoveError] = useState<string | null>(null);
  const [removing, setRemoving] = useState(false);

  const reloadFiles = useCallback(async (withRemoved: boolean) => {
    try {
      const next = await customersApi.listFiles(customerId, withRemoved);
      setFiles(next);
    } catch (err) {
      notify.apiError(err);
    }
  }, [customerId, notify]);

  useEffect(() => {
    setFiles(initialFiles);
  }, [initialFiles]);

  async function handleToggleRemoved(checked: boolean) {
    setIncludeRemoved(checked);
    await reloadFiles(checked);
  }

  async function handleUpload() {
    if (!(pendingFile instanceof File)) return;
    setUploading(true);
    setUploadError(null);
    try {
      await customersApi.uploadFile(customerId, fileType, pendingFile);
      setPendingFile(null);
      notify.success(t('customers:messages.fileUploaded'));
      await reloadFiles(includeRemoved);
    } catch (err) {
      setUploadError(resolveErrorMessage(toApiError(err), t));
    } finally {
      setUploading(false);
    }
  }

  function handleOpenPreview(file: CustomerFileResponse) {
    const activePreviewDocs = files
      .filter((f) => f.active || canEdit)
      .map((f) => ({
        id: f.id,
        fileName: f.fileName,
        contentType: f.contentType,
        getLink: () => customersApi.fileLink(customerId, f.id),
      }));
    const idx = activePreviewDocs.findIndex((d) => d.id === file.id);
    if (idx >= 0) {
      openPreview(activePreviewDocs, idx);
    }
  }

  async function handleConfirmRemove() {
    if (!removingFile) return;
    const trimmed = removeReason.trim();
    if (trimmed.length < 5 || trimmed.length > 200) {
      setRemoveError(t('customers:validation.REASON_LENGTH'));
      return;
    }
    setRemoving(true);
    setRemoveError(null);
    try {
      await customersApi.removeFile(customerId, removingFile.id, trimmed);
      setRemovingFile(null);
      setRemoveReason('');
      notify.success(t('customers:messages.fileRemoved'));
      await reloadFiles(includeRemoved);
    } catch (err) {
      setRemoveError(resolveErrorMessage(toApiError(err), t));
    } finally {
      setRemoving(false);
    }
  }

  const grouped = CUSTOMER_FILE_TYPES.map((type) => ({
    type,
    items: files.filter((f) => f.fileType === type),
  })).filter((g) => g.items.length > 0);

  return (
    <Stack spacing={3}>
      <Can action="customer.edit">
        <Paper variant="outlined" sx={{ p: 2 }}>
          <Stack spacing={2}>
            {uploadError && <Alert severity="error">{uploadError}</Alert>}
            <Stack direction={{ xs: 'column', sm: 'row' }} spacing={2} alignItems={{ sm: 'flex-start' }}>
              <FormControl sx={{ minWidth: 220 }}>
                <InputLabel id="customer-file-type-label">{t('customers:fields.fileType')}</InputLabel>
                <Select
                  labelId="customer-file-type-label"
                  label={t('customers:fields.fileType')}
                  value={fileType}
                  onChange={(e) => setFileType(e.target.value)}
                >
                  {CUSTOMER_FILE_TYPES.map((ft) => (
                    <MenuItem key={ft} value={ft}>
                      {t(`customers:fileTypes.${ft}`)}
                    </MenuItem>
                  ))}
                </Select>
              </FormControl>
              <Box sx={{ flex: 1 }}>
                <FileUploadField
                  label={t('customers:actions.upload')}
                  value={pendingFile}
                  onChange={setPendingFile}
                />
              </Box>
              <Button
                variant="contained"
                onClick={handleUpload}
                disabled={!(pendingFile instanceof File) || uploading}
                sx={{ alignSelf: { xs: 'stretch', sm: 'center' } }}
              >
                {t('customers:actions.upload')}
              </Button>
            </Stack>
          </Stack>
        </Paper>
      </Can>

      {canEdit && (
        <Box>
          <FormControlLabel
            control={
              <Switch
                checked={includeRemoved}
                onChange={(e) => handleToggleRemoved(e.target.checked)}
              />
            }
            label={t('customers:profile.showRemoved')}
          />
        </Box>
      )}

      {grouped.length === 0 ? (
        <Typography color="text.secondary">{t('customers:profile.noFiles')}</Typography>
      ) : (
        <Stack spacing={2}>
          {grouped.map((group) => (
            <Paper key={group.type} variant="outlined" sx={{ p: 2 }}>
              <Typography variant="subtitle2" sx={{ mb: 1 }}>
                {t(`customers:fileTypes.${group.type}`)}
              </Typography>
              <Stack spacing={1}>
                {group.items.map((f) => (
                  <Stack
                    key={f.id}
                    direction={{ xs: 'column', sm: 'row' }}
                    justifyContent="space-between"
                    alignItems={{ sm: 'center' }}
                    spacing={1}
                    sx={{ py: 0.5, borderTop: '1px solid', borderColor: 'divider' }}
                  >
                    <Box>
                      <Stack direction="row" spacing={1} alignItems="center">
                        <Typography variant="body2" fontWeight={500}>
                          {f.fileName}
                        </Typography>
                        {!f.active && (
                          <Chip label={t('customers:badges.removed')} size="small" color="default" />
                        )}
                      </Stack>
                      <Typography variant="caption" color="text.secondary">
                        {formatDateTime(f.uploadedAt)} · {f.uploadedByName}
                        {f.removeReason ? ` · ${f.removeReason}` : ''}
                      </Typography>
                    </Box>
                    <Stack direction="row" spacing={1}>
                      <Button
                        size="small"
                        startIcon={<VisibilityIcon />}
                        onClick={() => handleOpenPreview(f)}
                      >
                        {t('customers:actions.preview')}
                      </Button>
                      {f.active && canEdit && (
                        <Button
                          size="small"
                          color="error"
                          startIcon={<DeleteOutlineIcon />}
                          onClick={() => {
                            setRemovingFile(f);
                            setRemoveReason('');
                            setRemoveError(null);
                          }}
                        >
                          {t('customers:actions.remove')}
                        </Button>
                      )}
                    </Stack>
                  </Stack>
                ))}
              </Stack>
            </Paper>
          ))}
        </Stack>
      )}

      <Dialog open={Boolean(removingFile)} onClose={removing ? undefined : () => setRemovingFile(null)} maxWidth="xs" fullWidth>
        <DialogTitle>{t('customers:dialogs.removeFileTitle')}</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            {removeError && <Alert severity="error">{removeError}</Alert>}
            <Typography variant="body2">{removingFile?.fileName}</Typography>
            <TextField
              label={t('customers:fields.reason')}
              value={removeReason}
              onChange={(e) => setRemoveReason(e.target.value)}
              required
              multiline
              minRows={2}
              error={Boolean(removeError)}
              fullWidth
            />
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setRemovingFile(null)} disabled={removing}>
            {t('customers:actions.cancel')}
          </Button>
          <Button color="error" variant="contained" onClick={handleConfirmRemove} disabled={removing}>
            {t('customers:actions.remove')}
          </Button>
        </DialogActions>
      </Dialog>
    </Stack>
  );
}
