import { useCallback, useEffect, useRef, useState } from 'react';
import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  CircularProgress,
  Dialog,
  DialogContent,
  DialogTitle,
  IconButton,
  Stack,
  Tooltip,
  Typography,
  useMediaQuery,
  useTheme,
} from '@mui/material';
import ChevronLeftIcon from '@mui/icons-material/ChevronLeft';
import ChevronRightIcon from '@mui/icons-material/ChevronRight';
import CloseIcon from '@mui/icons-material/Close';
import DownloadIcon from '@mui/icons-material/Download';
import OpenInNewIcon from '@mui/icons-material/OpenInNew';
import PictureAsPdfIcon from '@mui/icons-material/PictureAsPdf';
import RotateLeftIcon from '@mui/icons-material/RotateLeft';
import RotateRightIcon from '@mui/icons-material/RotateRight';
import ZoomInIcon from '@mui/icons-material/ZoomIn';
import ZoomOutIcon from '@mui/icons-material/ZoomOut';
import { useTranslation } from 'react-i18next';
import { apiClient, toApiErrorAsync } from '../api/client';
import { resolveErrorMessage } from '../api/errorMessage';
import { toRelativeApiPath, type FileViewLink, type PreviewDocument } from './types';

interface DocumentPreviewDialogProps {
  open: boolean;
  docs: PreviewDocument[];
  index: number;
  onIndexChange: (nextIndex: number) => void;
  onClose: () => void;
}

const MIN_ZOOM = 25;
const MAX_ZOOM = 400;
const ZOOM_STEP = 25;

export function DocumentPreviewDialog({
  open,
  docs,
  index,
  onIndexChange,
  onClose,
}: DocumentPreviewDialogProps) {
  const { t } = useTranslation(['shared', 'errors', 'common']);
  const theme = useTheme();
  const isPhone = useMediaQuery(theme.breakpoints.down('md'));

  const [loading, setLoading] = useState(false);
  const [errorText, setErrorText] = useState<string | null>(null);
  const [mediaUrl, setMediaUrl] = useState<string | null>(null);
  const [resolvedLink, setResolvedLink] = useState<FileViewLink | null>(null);
  const [zoom, setZoom] = useState(100);
  const [rotation, setRotation] = useState(0);
  const [reloadNonce, setReloadNonce] = useState(0);

  const objectUrlRef = useRef<string | null>(null);

  const revokeCurrentObjectUrl = useCallback(() => {
    if (objectUrlRef.current) {
      URL.revokeObjectURL(objectUrlRef.current);
      objectUrlRef.current = null;
    }
  }, []);

  const currentDoc = open && docs.length > 0 ? docs[Math.min(index, docs.length - 1)] : null;
  const hasMultiple = docs.length > 1;

  useEffect(() => {
    if (!open || !currentDoc) {
      revokeCurrentObjectUrl();
      setMediaUrl(null);
      setResolvedLink(null);
      setErrorText(null);
      return;
    }

    let cancelled = false;
    revokeCurrentObjectUrl();
    setMediaUrl(null);
    setResolvedLink(null);
    setErrorText(null);
    setLoading(true);
    setZoom(100);
    setRotation(0);

    async function load() {
      if (!currentDoc) return;
      try {
        const link = await currentDoc.getLink();
        if (cancelled) return;
        setResolvedLink(link);

        const apiPath = toRelativeApiPath(link.url);
        if (apiPath !== null) {
          const response = await apiClient.get<Blob>(apiPath, {
            responseType: 'blob',
            suppressForbiddenNotification: true,
          });
          if (cancelled) return;
          const objUrl = URL.createObjectURL(response.data);
          objectUrlRef.current = objUrl;
          setMediaUrl(objUrl);
        } else {
          setMediaUrl(link.url);
        }
      } catch (err) {
        if (cancelled) return;
        const apiError = await toApiErrorAsync(err);
        setErrorText(resolveErrorMessage(apiError, t) || t('shared:preview.loadError'));
      } finally {
        if (!cancelled) {
          setLoading(false);
        }
      }
    }

    void load();

    return () => {
      cancelled = true;
      revokeCurrentObjectUrl();
    };
  }, [open, currentDoc, reloadNonce, revokeCurrentObjectUrl, t]);

  useEffect(() => {
    if (!open) return;
    function handleKeyDown(event: KeyboardEvent) {
      if (event.key === 'Escape') {
        onClose();
      } else if (event.key === 'ArrowLeft' && hasMultiple && index > 0) {
        onIndexChange(index - 1);
      } else if (event.key === 'ArrowRight' && hasMultiple && index < docs.length - 1) {
        onIndexChange(index + 1);
      }
    }
    window.addEventListener('keydown', handleKeyDown);
    return () => {
      window.removeEventListener('keydown', handleKeyDown);
    };
  }, [open, hasMultiple, index, docs.length, onIndexChange, onClose]);

  const effectiveName = resolvedLink?.fileName ?? currentDoc?.fileName ?? '';
  const effectiveType = (resolvedLink?.contentType ?? currentDoc?.contentType ?? '').toLowerCase();
  const isPdf = effectiveType === 'application/pdf' || effectiveName.toLowerCase().endsWith('.pdf');

  function handleDownload() {
    if (!mediaUrl) return;
    const anchor = document.createElement('a');
    anchor.href = mediaUrl;
    anchor.download = effectiveName || 'document';
    document.body.appendChild(anchor);
    anchor.click();
    anchor.remove();
  }

  return (
    <Dialog
      open={open}
      onClose={onClose}
      fullScreen={isPhone}
      fullWidth
      maxWidth="md"
    >
      <DialogTitle sx={{ py: 1.5, pr: 2 }}>
        <Stack direction="row" alignItems="center" justifyContent="space-between" spacing={1}>
          <Stack direction="row" alignItems="center" spacing={1.5} sx={{ minWidth: 0 }}>
            <Typography variant="subtitle1" noWrap>
              {effectiveName}
            </Typography>
            {hasMultiple ? (
              <Typography variant="caption" color="text.secondary" sx={{ whiteSpace: 'nowrap' }}>
                {t('shared:preview.countOf', { current: index + 1, total: docs.length })}
              </Typography>
            ) : null}
          </Stack>

          <Stack direction="row" alignItems="center" spacing={0.5}>
            {!isPdf ? (
              <>
                <Tooltip title={t('shared:preview.zoomOut')}>
                  <span>
                    <IconButton
                      size="small"
                      aria-label={t('shared:preview.zoomOut')}
                      disabled={!mediaUrl || zoom <= MIN_ZOOM}
                      onClick={() => setZoom((z) => Math.max(MIN_ZOOM, z - ZOOM_STEP))}
                    >
                      <ZoomOutIcon fontSize="small" />
                    </IconButton>
                  </span>
                </Tooltip>
                <Tooltip title={t('shared:preview.zoomIn')}>
                  <span>
                    <IconButton
                      size="small"
                      aria-label={t('shared:preview.zoomIn')}
                      disabled={!mediaUrl || zoom >= MAX_ZOOM}
                      onClick={() => setZoom((z) => Math.min(MAX_ZOOM, z + ZOOM_STEP))}
                    >
                      <ZoomInIcon fontSize="small" />
                    </IconButton>
                  </span>
                </Tooltip>
                <Tooltip title={t('shared:preview.rotateLeft')}>
                  <span>
                    <IconButton
                      size="small"
                      aria-label={t('shared:preview.rotateLeft')}
                      disabled={!mediaUrl}
                      onClick={() => setRotation((r) => r - 90)}
                    >
                      <RotateLeftIcon fontSize="small" />
                    </IconButton>
                  </span>
                </Tooltip>
                <Tooltip title={t('shared:preview.rotateRight')}>
                  <span>
                    <IconButton
                      size="small"
                      aria-label={t('shared:preview.rotateRight')}
                      disabled={!mediaUrl}
                      onClick={() => setRotation((r) => r + 90)}
                    >
                      <RotateRightIcon fontSize="small" />
                    </IconButton>
                  </span>
                </Tooltip>
              </>
            ) : null}

            <Tooltip title={t('shared:preview.download')}>
              <span>
                <IconButton
                  size="small"
                  aria-label={t('shared:preview.download')}
                  disabled={!mediaUrl}
                  onClick={handleDownload}
                >
                  <DownloadIcon fontSize="small" />
                </IconButton>
              </span>
            </Tooltip>
            <Tooltip title={t('shared:preview.close')}>
              <IconButton size="small" aria-label={t('shared:preview.close')} onClick={onClose}>
                <CloseIcon fontSize="small" />
              </IconButton>
            </Tooltip>
          </Stack>
        </Stack>
      </DialogTitle>

      <DialogContent
        dividers
        sx={{
          position: 'relative',
          minHeight: isPhone ? 'calc(100vh - 72px)' : 480,
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'center',
          overflow: 'auto',
          bgcolor: 'grey.100',
        }}
      >
        {hasMultiple ? (
          <IconButton
            aria-label={t('shared:preview.previous')}
            disabled={index <= 0}
            onClick={() => onIndexChange(index - 1)}
            sx={{ position: 'absolute', left: 8, zIndex: 2, bgcolor: 'background.paper' }}
          >
            <ChevronLeftIcon />
          </IconButton>
        ) : null}

        {loading ? (
          <CircularProgress />
        ) : errorText ? (
          <Stack spacing={2} alignItems="center" sx={{ maxWidth: 400 }}>
            <Alert severity="error">{errorText}</Alert>
            <Button variant="outlined" onClick={() => setReloadNonce((n) => n + 1)}>
              {t('shared:preview.tryAgain')}
            </Button>
          </Stack>
        ) : mediaUrl ? (
          isPdf ? (
            isPhone ? (
              <Card sx={{ maxWidth: 340, width: '100%' }}>
                <CardContent>
                  <Stack spacing={2} alignItems="center" textAlign="center">
                    <PictureAsPdfIcon color="error" sx={{ fontSize: 48 }} />
                    <Typography variant="subtitle1">{effectiveName}</Typography>
                    <Typography variant="body2" color="text.secondary">
                      {t('shared:preview.pdfMobileHint')}
                    </Typography>
                    <Button
                      variant="contained"
                      startIcon={<OpenInNewIcon />}
                      onClick={() => window.open(mediaUrl, '_blank', 'noopener,noreferrer')}
                    >
                      {t('shared:preview.openPdf')}
                    </Button>
                  </Stack>
                </CardContent>
              </Card>
            ) : (
              <Box
                component="iframe"
                data-testid="preview-pdf-frame"
                title={effectiveName}
                src={mediaUrl}
                sx={{ width: '100%', height: 520, border: 0, bgcolor: 'common.white' }}
              />
            )
          ) : (
            <Box
              component="img"
              data-testid="preview-image"
              src={mediaUrl}
              alt={effectiveName}
              sx={{
                maxWidth: '100%',
                maxHeight: isPhone ? '75vh' : 500,
                objectFit: 'contain',
                transform: `scale(${zoom / 100}) rotate(${rotation}deg)`,
                transition: 'transform 150ms ease',
              }}
            />
          )
        ) : null}

        {hasMultiple ? (
          <IconButton
            aria-label={t('shared:preview.next')}
            disabled={index >= docs.length - 1}
            onClick={() => onIndexChange(index + 1)}
            sx={{ position: 'absolute', right: 8, zIndex: 2, bgcolor: 'background.paper' }}
          >
            <ChevronRightIcon />
          </IconButton>
        ) : null}
      </DialogContent>
    </Dialog>
  );
}
