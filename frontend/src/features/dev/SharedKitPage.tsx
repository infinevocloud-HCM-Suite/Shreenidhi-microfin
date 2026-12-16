import { useMemo, useState } from 'react';
import {
  Box,
  Button,
  Card,
  CardContent,
  LinearProgress,
  Stack,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { apiClient } from '../../shared/api/client';
import { uploadFiles } from '../../shared/api/upload';
import { useConfirm } from '../../shared/feedback/useConfirm';
import { useNotify } from '../../shared/feedback/useNotify';
import { FileUploadField, type FileFieldValue } from '../../shared/files/FileUploadField';
import type { FileViewLink, PreviewDocument } from '../../shared/files/types';
import { useDocumentPreview } from '../../shared/files/useDocumentPreview';
import { FilterBar } from '../../shared/filters/FilterBar';
import type { FilterField } from '../../shared/filters/types';

export function SharedKitPage() {
  const { t } = useTranslation(['shared']);
  const notify = useNotify();
  const confirm = useConfirm();
  const openPreview = useDocumentPreview();

  const [confirmResult, setConfirmResult] = useState<string>('');
  const [pickedFile, setPickedFile] = useState<FileFieldValue>(null);
  const [uploadProgress, setUploadProgress] = useState<number>(0);
  const [uploading, setUploading] = useState(false);

  const filterFields = useMemo<FilterField[]>(
    () => [
      { name: 'q', type: 'search', labelKey: 'shared:filters.search' },
      {
        name: 'branchId',
        type: 'branch',
        labelKey: 'shared:filters.branch',
        permission: 'user.view',
      },
      {
        name: 'status',
        type: 'select',
        labelKey: 'shared:devKit.status',
        options: [
          { value: 'ACTIVE', labelKey: 'shared:devKit.active' },
          { value: 'CLOSED', labelKey: 'shared:devKit.closed' },
        ],
      },
      { name: 'dateRange', type: 'dateRange', labelKey: 'shared:filters.from', maxSpanDays: 90 },
    ],
    [],
  );

  const previewDocs = useMemo<PreviewDocument[]>(
    () => [
      {
        id: 1,
        fileName: 'shop-front.jpg',
        contentType: 'image/jpeg',
        getLink: async () =>
          (await apiClient.get<FileViewLink>('/dev/links/1', { suppressForbiddenNotification: true }))
            .data,
      },
      {
        id: 2,
        fileName: 'statement.pdf',
        contentType: 'application/pdf',
        getLink: async () =>
          (await apiClient.get<FileViewLink>('/dev/links/2', { suppressForbiddenNotification: true }))
            .data,
      },
    ],
    [],
  );

  const brokenDoc = useMemo<PreviewDocument>(
    () => ({
      id: 3,
      fileName: 'expired-doc.jpg',
      contentType: 'image/jpeg',
      getLink: async () =>
        (
          await apiClient.get<FileViewLink>('/dev/links/expired', {
            suppressForbiddenNotification: true,
          })
        ).data,
    }),
    [],
  );

  async function handleConfirmClick() {
    const res = await confirm({
      title: t('shared:devKit.confirmTitle'),
      message: t('shared:devKit.confirmMsg'),
      destructive: true,
      reason: { label: t('shared:devKit.confirmReasonLabel'), required: true },
    });
    setConfirmResult(JSON.stringify(res));
  }

  async function handleSendUpload() {
    if (!(pickedFile instanceof File)) return;
    setUploading(true);
    setUploadProgress(0);
    try {
      await uploadFiles('/dev/upload', { file: pickedFile }, { onProgress: setUploadProgress });
    } catch (err) {
      notify.apiError(err);
    } finally {
      setUploading(false);
    }
  }

  return (
    <Stack spacing={3}>
      <Typography variant="h4" component="h1">
        {t('shared:devKit.title')}
      </Typography>

      <Card>
        <CardContent>
          <FilterBar fields={filterFields} />
        </CardContent>
      </Card>

      <Card>
        <CardContent>
          <Stack direction="row" spacing={1.5} flexWrap="wrap" useFlexGap>
            <Button variant="outlined" onClick={() => openPreview(previewDocs, 0)}>
              {t('shared:devKit.previewBtn')}
            </Button>
            <Button
              variant="outlined"
              data-testid="open-pdf-preview-btn"
              onClick={() => openPreview([previewDocs[1]], 0)}
            >
              {t('shared:preview.openPdf')}
            </Button>
            <Button variant="outlined" onClick={() => openPreview([brokenDoc], 0)}>
              {t('shared:devKit.previewBrokenBtn')}
            </Button>
            <Button variant="contained" onClick={() => notify.success('shared:devKit.notifySuccessMsg')}>
              {t('shared:devKit.notifySuccessBtn')}
            </Button>
            <Button
              variant="contained"
              color="error"
              onClick={() =>
                notify.apiError({
                  status: 413,
                  code: 'FILE_TOO_LARGE',
                  title: 'Payload Too Large',
                  detail: 'Too large',
                  requestId: '0000111122223f9a01bc',
                })
              }
            >
              {t('shared:devKit.notifyApiErrorBtn')}
            </Button>
            <Button variant="outlined" color="error" onClick={() => void handleConfirmClick()}>
              {t('shared:devKit.confirmBtn')}
            </Button>
          </Stack>
          {confirmResult ? (
            <Box sx={{ mt: 1.5 }} data-testid="confirm-result">
              <Typography variant="body2">{confirmResult}</Typography>
            </Box>
          ) : null}
        </CardContent>
      </Card>

      <Card>
        <CardContent>
          <Stack spacing={2} sx={{ maxWidth: 420 }}>
            <FileUploadField
              label={t('shared:devKit.uploadLabel')}
              value={pickedFile}
              onChange={(next) => {
                setPickedFile(next);
                setUploadProgress(0);
              }}
            />
            {pickedFile instanceof File ? (
              <>
                <Typography variant="caption" data-testid="picked-file-info">
                  {t('shared:devKit.uploadInfo', {
                    name: pickedFile.name,
                    type: pickedFile.type,
                    size: pickedFile.size,
                  })}
                </Typography>
                <Button
                  variant="contained"
                  disabled={uploading}
                  onClick={() => void handleSendUpload()}
                >
                  {t('shared:devKit.uploadSubmitBtn')}
                </Button>
              </>
            ) : null}
            {uploadProgress > 0 ? (
              <Box data-testid="upload-progress" data-value={uploadProgress}>
                <LinearProgress variant="determinate" value={uploadProgress} />
              </Box>
            ) : null}
          </Stack>
        </CardContent>
      </Card>
    </Stack>
  );
}
