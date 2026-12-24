import { useCallback, useEffect, useState } from 'react';
import {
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
  membersApi,
  type LookupValueOption,
  type MemberFileAppliesTo,
  type MemberFileResponse,
} from './membersApi';

const ALLOWED_FILE_CODES = new Set(['PHOTO', 'AADHAAR', 'PAN', 'ADDRESS_PROOF', 'SIGNATURE', 'OTHER']);

interface Props {
  memberId: number;
  hasNominee: boolean;
  initialFiles: MemberFileResponse[];
}

export function MemberFilesPanel({ memberId, hasNominee, initialFiles }: Props) {
  const { t } = useTranslation(['members', 'errors']);
  const notify = useNotify();
  const openPreview = useDocumentPreview();
  const canEdit = useCan('member.edit');

  const [files, setFiles] = useState<MemberFileResponse[]>(initialFiles);
  const [fileTypeOptions, setFileTypeOptions] = useState<LookupValueOption[]>([]);
  const [includeRemoved, setIncludeRemoved] = useState(false);
  const [appliesTo, setAppliesTo] = useState<MemberFileAppliesTo>('MEMBER');
  const [fileType, setFileType] = useState<string>('PHOTO');
  const [selectedFile, setSelectedFile] = useState<FileFieldValue | null>(null);
  const [uploading, setUploading] = useState(false);

  const [removingFile, setRemovingFile] = useState<MemberFileResponse | null>(null);
  const [removeReason, setRemoveReason] = useState('');
  const [removeError, setRemoveError] = useState('');
  const [removing, setRemoving] = useState(false);

  useEffect(() => {
    void membersApi.lookups('FILE_TYPE')
      .then((list) => setFileTypeOptions(list.filter((v) => v.active && ALLOWED_FILE_CODES.has(v.code))))
      .catch(() => {});
  }, []);

  const reload = useCallback(async (withRemoved: boolean) => {
    try {
      const list = await membersApi.listFiles(memberId, withRemoved);
      setFiles(list);
    } catch (err) {
      notify.error(resolveErrorMessage(toApiError(err), t));
    }
  }, [memberId, notify, t]);

  useEffect(() => {
    setFiles(initialFiles);
  }, [initialFiles]);

  const handleUpload = async () => {
    if (!(selectedFile instanceof File)) return;
    setUploading(true);
    try {
      await membersApi.uploadFile(memberId, selectedFile, fileType, appliesTo);
      notify.success(t('members:messages.fileUploaded'));
      setSelectedFile(null);
      await reload(includeRemoved);
    } catch (err) {
      notify.error(resolveErrorMessage(toApiError(err), t));
    } finally {
      setUploading(false);
    }
  };

  const handlePreview = (file: MemberFileResponse) => {
    const previewDocs = files
      .filter((f) => f.active || canEdit)
      .map((f) => ({
        id: f.id,
        fileName: f.fileName,
        contentType: f.contentType,
        getLink: () => membersApi.fileLink(memberId, f.id),
      }));
    const idx = previewDocs.findIndex((d) => d.id === file.id);
    if (idx >= 0) {
      openPreview(previewDocs, idx);
    }
  };

  const handleRemove = async () => {
    if (!removingFile) return;
    if (removeReason.trim().length < 5 || removeReason.trim().length > 200) {
      setRemoveError(t('members:errors.REASON_REQUIRED'));
      return;
    }
    setRemoving(true);
    try {
      await membersApi.removeFile(memberId, removingFile.id, removeReason.trim());
      notify.success(t('members:messages.fileRemoved'));
      setRemovingFile(null);
      setRemoveReason('');
      setRemoveError('');
      await reload(includeRemoved);
    } catch (err) {
      notify.error(resolveErrorMessage(toApiError(err), t));
    } finally {
      setRemoving(false);
    }
  };

  const options = fileTypeOptions.length > 0
    ? fileTypeOptions
    : Array.from(ALLOWED_FILE_CODES).map((code, i) => ({
        id: i,
        code,
        label: t(`members:fileTypes.${code}`),
        active: true,
      }));

  return (
    <Stack spacing={2}>
      <Can action="member.edit">
        <Paper variant="outlined" sx={{ p: 2 }}>
          <Stack direction={{ xs: 'column', sm: 'row' }} spacing={2} alignItems={{ sm: 'center' }} flexWrap="wrap">
            <FormControl size="small" sx={{ minWidth: 160 }}>
              <InputLabel>{t('members:fields.appliesTo')}</InputLabel>
              <Select
                label={t('members:fields.appliesTo')}
                value={appliesTo}
                onChange={(e) => setAppliesTo(e.target.value as MemberFileAppliesTo)}
              >
                <MenuItem value="MEMBER">{t('members:appliesTo.MEMBER')}</MenuItem>
                <MenuItem value="NOMINEE" disabled={!hasNominee}>{t('members:appliesTo.NOMINEE')}</MenuItem>
              </Select>
            </FormControl>

            <FormControl size="small" sx={{ minWidth: 180 }}>
              <InputLabel>{t('members:fields.fileType')}</InputLabel>
              <Select
                label={t('members:fields.fileType')}
                value={fileType}
                onChange={(e) => setFileType(e.target.value)}
              >
                {options.map((opt) => (
                  <MenuItem key={opt.code} value={opt.code}>
                    {opt.label}
                  </MenuItem>
                ))}
              </Select>
            </FormControl>

            <Box flex={1} minWidth={220}>
              <FileUploadField
                value={selectedFile}
                onChange={setSelectedFile}
                label={t('members:actions.upload')}
              />
            </Box>

            <Button
              variant="contained"
              disabled={!selectedFile || uploading}
              onClick={() => void handleUpload()}
            >
              {t('members:actions.upload')}
            </Button>
          </Stack>
        </Paper>
      </Can>

      {canEdit && (
        <Box display="flex" justifyContent="flex-end">
          <FormControlLabel
            control={
              <Switch
                checked={includeRemoved}
                onChange={(e) => {
                  const next = e.target.checked;
                  setIncludeRemoved(next);
                  void reload(next);
                }}
              />
            }
            label={t('members:fields.includeRemoved')}
          />
        </Box>
      )}

      {files.length === 0 ? (
        <Paper variant="outlined" sx={{ p: 3, textAlign: 'center' }}>
          <Typography color="text.secondary">{t('members:files.empty')}</Typography>
        </Paper>
      ) : (
        <Stack spacing={1}>
          {files.map((f) => (
            <Paper key={f.id} variant="outlined" sx={{ p: 1.5 }}>
              <Stack direction="row" justifyContent="space-between" alignItems="center" flexWrap="wrap" gap={1}>
                <Box>
                  <Stack direction="row" spacing={1} alignItems="center">
                    <Typography variant="subtitle2">{f.fileTypeLabel}</Typography>
                    <Chip
                      size="small"
                      color={f.appliesTo === 'NOMINEE' ? 'info' : 'default'}
                      label={t(`members:appliesTo.${f.appliesTo}`)}
                    />
                    {!f.active && (
                      <Chip size="small" color="default" label={t('members:badges.removed')} />
                    )}
                  </Stack>
                  <Typography variant="body2" color="text.secondary">
                    {f.fileName} · {formatDateTime(f.uploadedAt)}{f.uploadedByName ? ` · ${f.uploadedByName}` : ''}
                  </Typography>
                  {!f.active && f.removeReason && (
                    <Typography variant="caption" color="error">
                      {f.removeReason}
                    </Typography>
                  )}
                </Box>
                <Stack direction="row" spacing={1}>
                  <Button size="small" startIcon={<VisibilityIcon />} onClick={() => handlePreview(f)}>
                    {t('members:actions.preview')}
                  </Button>
                  {f.active && (
                    <Can action="member.edit">
                      <Button
                        size="small"
                        color="error"
                        startIcon={<DeleteOutlineIcon />}
                        onClick={() => setRemovingFile(f)}
                      >
                        {t('members:actions.remove')}
                      </Button>
                    </Can>
                  )}
                </Stack>
              </Stack>
            </Paper>
          ))}
        </Stack>
      )}

      <Dialog open={Boolean(removingFile)} onClose={() => setRemovingFile(null)} maxWidth="xs" fullWidth>
        <DialogTitle>{t('members:files.removeTitle')}</DialogTitle>
        <DialogContent>
          <TextField
            fullWidth
            size="small"
            required
            multiline
            minRows={2}
            sx={{ mt: 1 }}
            label={t('members:fields.reason')}
            value={removeReason}
            onChange={(e) => setRemoveReason(e.target.value)}
            error={Boolean(removeError)}
            helperText={removeError}
          />
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setRemovingFile(null)}>{t('members:actions.cancel')}</Button>
          <Button color="error" variant="contained" disabled={removing} onClick={() => void handleRemove()}>
            {t('members:files.removeConfirm')}
          </Button>
        </DialogActions>
      </Dialog>
    </Stack>
  );
}
