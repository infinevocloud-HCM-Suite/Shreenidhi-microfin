import { useEffect, useId, useRef, useState, type ChangeEvent } from 'react';
import {
  Box,
  Button,
  Dialog,
  DialogContent,
  DialogTitle,
  FormHelperText,
  List,
  ListItemButton,
  ListItemIcon,
  ListItemText,
  Paper,
  Stack,
  Typography,
  useMediaQuery,
  useTheme,
} from '@mui/material';
import CameraAltIcon from '@mui/icons-material/CameraAlt';
import DeleteOutlineIcon from '@mui/icons-material/DeleteOutline';
import FolderOpenIcon from '@mui/icons-material/FolderOpen';
import PictureAsPdfIcon from '@mui/icons-material/PictureAsPdf';
import UploadFileIcon from '@mui/icons-material/UploadFile';
import { useTranslation } from 'react-i18next';
import { DEFAULT_UPLOAD_ACCEPT, detectClientKind, validateClientFile } from './limits';
import { preShrinkImage } from './preShrink';
import type { ExistingFile } from './types';
import { useDocumentPreview } from './useDocumentPreview';

export type FileFieldValue = File | ExistingFile | null;

export interface FileUploadFieldProps {
  label: string;
  accept?: string;
  required?: boolean;
  value: FileFieldValue;
  onChange: (value: FileFieldValue) => void;
  error?: string | null;
  disabled?: boolean;
}

function isFileInstance(value: FileFieldValue): value is File {
  return typeof File !== 'undefined' && value instanceof File;
}

export function FileUploadField({
  label,
  accept = DEFAULT_UPLOAD_ACCEPT,
  required = false,
  value,
  onChange,
  error,
  disabled = false,
}: FileUploadFieldProps) {
  const { t } = useTranslation(['shared', 'common']);
  const theme = useTheme();
  const isPhone = useMediaQuery(theme.breakpoints.down('md'));
  const openPreview = useDocumentPreview();
  const inputId = useId();

  const fileInputRef = useRef<HTMLInputElement | null>(null);
  const cameraInputRef = useRef<HTMLInputElement | null>(null);

  const [preparing, setPreparing] = useState(false);
  const [localError, setLocalError] = useState<string | null>(null);
  const [choiceOpen, setChoiceOpen] = useState(false);
  const [thumbUrl, setThumbUrl] = useState<string | null>(null);

  useEffect(() => {
    if (isFileInstance(value) && value.type.startsWith('image/')) {
      const url = URL.createObjectURL(value);
      setThumbUrl(url);
      return () => {
        URL.revokeObjectURL(url);
      };
    }
    setThumbUrl(null);
    return undefined;
  }, [value]);

  async function handlePicked(rawFile: File | undefined) {
    if (!rawFile) return;
    setLocalError(null);

    const kind = detectClientKind(rawFile);
    if (!kind) {
      setLocalError(t('shared:upload.errorType'));
      return;
    }

    let candidate = rawFile;
    if (kind === 'image') {
      setPreparing(true);
      try {
        candidate = await preShrinkImage(rawFile);
      } finally {
        setPreparing(false);
      }
    }

    const checked = validateClientFile(candidate);
    if (!checked.ok) {
      if (checked.code === 'tooLargePdf') {
        setLocalError(t('shared:upload.errorTooLargePdf'));
      } else if (checked.code === 'tooLargeImage') {
        setLocalError(t('shared:upload.errorTooLargeImage'));
      } else {
        setLocalError(t('shared:upload.errorType'));
      }
      return;
    }

    onChange(candidate);
  }

  function onInputChange(event: ChangeEvent<HTMLInputElement>) {
    const file = event.target.files?.[0];
    event.target.value = '';
    setChoiceOpen(false);
    void handlePicked(file);
  }

  function handleUploadClick() {
    if (disabled || preparing) return;
    if (isPhone) {
      setChoiceOpen(true);
    } else {
      fileInputRef.current?.click();
    }
  }

  const displayedError = error ?? localError;
  const isLocalFile = isFileInstance(value);
  const isPdf = value
    ? isLocalFile
      ? detectClientKind(value) === 'pdf'
      : value.contentType === 'application/pdf' || value.fileName.toLowerCase().endsWith('.pdf')
    : false;

  return (
    <Box>
      <Typography variant="subtitle2" component="label" htmlFor={inputId} gutterBottom display="block">
        {label}
        {required ? ' *' : ''}
      </Typography>

      <input
        id={inputId}
        ref={fileInputRef}
        type="file"
        accept={accept}
        onChange={onInputChange}
        style={{ display: 'none' }}
      />
      <input
        ref={cameraInputRef}
        type="file"
        accept="image/*"
        capture="environment"
        onChange={onInputChange}
        style={{ display: 'none' }}
      />

      <Stack spacing={1.5}>
        <Box>
          <Button
            variant="outlined"
            startIcon={<UploadFileIcon />}
            disabled={disabled || preparing}
            onClick={handleUploadClick}
          >
            {preparing ? t('shared:upload.preparing') : t('shared:upload.upload')}
          </Button>
        </Box>

        {value ? (
          <Paper variant="outlined" sx={{ p: 1.5 }}>
            <Stack direction="row" spacing={1.5} alignItems="center" justifyContent="space-between">
              <Stack
                direction="row"
                spacing={1.5}
                alignItems="center"
                sx={{ minWidth: 0, cursor: isLocalFile ? 'default' : 'pointer' }}
                onClick={() => {
                  if (!isLocalFile) {
                    openPreview([value], 0);
                  }
                }}
              >
                {thumbUrl ? (
                  <Box
                    component="img"
                    src={thumbUrl}
                    alt={isLocalFile ? value.name : value.fileName}
                    sx={{ width: 48, height: 48, objectFit: 'cover', borderRadius: 1 }}
                  />
                ) : isPdf ? (
                  <PictureAsPdfIcon color="error" sx={{ fontSize: 36 }} />
                ) : (
                  <UploadFileIcon color="primary" sx={{ fontSize: 36 }} />
                )}
                <Box sx={{ minWidth: 0 }}>
                  <Typography variant="body2" noWrap>
                    {isLocalFile ? value.name : value.fileName}
                  </Typography>
                  {isLocalFile ? (
                    <Typography variant="caption" color="text.secondary">
                      {t('shared:upload.selectedSize', {
                        size: Math.max(1, Math.round(value.size / 1024)),
                      })}
                    </Typography>
                  ) : null}
                </Box>
              </Stack>

              <Button
                size="small"
                color="inherit"
                startIcon={<DeleteOutlineIcon />}
                disabled={disabled}
                onClick={() => {
                  setLocalError(null);
                  onChange(null);
                }}
              >
                {t('shared:upload.remove')}
              </Button>
            </Stack>
          </Paper>
        ) : null}
      </Stack>

      {displayedError ? <FormHelperText error>{displayedError}</FormHelperText> : null}

      <Dialog open={choiceOpen} onClose={() => setChoiceOpen(false)} maxWidth="xs" fullWidth>
        <DialogTitle>{t('shared:upload.chooseSource')}</DialogTitle>
        <DialogContent sx={{ p: 0 }}>
          <List>
            <ListItemButton onClick={() => cameraInputRef.current?.click()}>
              <ListItemIcon>
                <CameraAltIcon />
              </ListItemIcon>
              <ListItemText primary={t('shared:upload.camera')} />
            </ListItemButton>
            <ListItemButton onClick={() => fileInputRef.current?.click()}>
              <ListItemIcon>
                <FolderOpenIcon />
              </ListItemIcon>
              <ListItemText primary={t('shared:upload.files')} />
            </ListItemButton>
          </List>
        </DialogContent>
      </Dialog>
    </Box>
  );
}
