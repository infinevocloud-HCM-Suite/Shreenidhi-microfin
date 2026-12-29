import { useState } from 'react';
import {
  Alert,
  Button,
  Checkbox,
  FormControl,
  FormControlLabel,
  InputLabel,
  MenuItem,
  Paper,
  Radio,
  RadioGroup,
  Select,
  Stack,
  TextField,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { useNotify } from '../../../shared/feedback/useNotify';
import { FileUploadField, type FileFieldValue } from '../../../shared/files/FileUploadField';
import { useDocumentPreview } from '../../../shared/files/useDocumentPreview';
import { useCan } from '../../core/auth/useCan';
import { pipelineApi } from './pipelineApi';
import type {
  BusinessApplicationDetail,
  ShopRejectCause,
  ShopVerificationResult,
  ShopVerificationView,
} from './types';

interface Props {
  application: BusinessApplicationDetail;
  shop: ShopVerificationView;
  onUpdated: () => Promise<void>;
  onConflict: () => void;
}

const REJECT_CAUSES: ShopRejectCause[] = [
  'SHOP_NOT_FOUND',
  'CLOSED_PERMANENTLY',
  'ADDRESS_MISMATCH',
  'BUSINESS_MISMATCH',
  'INSUFFICIENT_STOCK',
  'OTHER',
];

export function ShopStageForm({ application, shop, onUpdated, onConflict }: Props) {
  const { t } = useTranslation(['pipeline', 'errors']);
  const notify = useNotify();
  const openPreview = useDocumentPreview();
  const canAct = useCan('pipeline.shop_verification.act');
  const isActionable = canAct && application.currentStage === 'SHOP_VERIFICATION';

  const [visitDate, setVisitDate] = useState(new Date().toISOString().slice(0, 10));
  const [addressVerified, setAddressVerified] = useState(true);
  const [activityVerified, setActivityVerified] = useState(true);
  const [existenceVerified, setExistenceVerified] = useState(true);
  const [result, setResult] = useState<ShopVerificationResult>('APPROVED');
  const [rejectCause, setRejectCause] = useState<ShopRejectCause>('SHOP_NOT_FOUND');
  const [remarks, setRemarks] = useState('');
  const [pendingPhoto, setPendingPhoto] = useState<FileFieldValue>(null);
  const [uploading, setUploading] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function handleUploadPhoto() {
    if (!(pendingPhoto instanceof File)) return;
    setUploading(true);
    setError(null);
    try {
      await pipelineApi.uploadFile(application.id, 'SHOP', 'SHOP_PHOTO', pendingPhoto);
      setPendingPhoto(null);
      await onUpdated();
    } catch (err) {
      setError(resolveErrorMessage(toApiError(err), t));
    } finally {
      setUploading(false);
    }
  }

  async function handleSubmit() {
    setSubmitting(true);
    setError(null);
    try {
      await pipelineApi.recordShopVerification(application.id, {
        version: shop.version,
        visitDate,
        addressVerified,
        activityVerified,
        existenceVerified,
        result,
        rejectCause: result === 'REJECTED' ? rejectCause : undefined,
        remarks: remarks.trim(),
      });
      notify.success(t('pipeline:shop.saved'));
      await onUpdated();
    } catch (err) {
      const apiErr = toApiError(err);
      if (apiErr.status === 409) {
        onConflict();
        return;
      }
      setError(resolveErrorMessage(apiErr, t));
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <Stack spacing={2} data-testid="shop-stage-form">
      <Typography variant="subtitle1" fontWeight={600}>
        {t('pipeline:shop.title')}
      </Typography>
      {error && <Alert severity="error">{error}</Alert>}

      <Stack spacing={1}>
        <Typography variant="body2" fontWeight={600}>
          {t('pipeline:shop.photos')} ({shop.shopFiles.filter((f) => f.active).length})
        </Typography>
        {shop.shopFiles
          .filter((f) => f.active)
          .map((f) => (
            <Stack key={f.id} direction="row" justifyContent="space-between" alignItems="center">
              <Typography variant="body2">{f.fileName}</Typography>
              <Button
                size="small"
                onClick={() =>
                  openPreview([
                    {
                      id: f.id,
                      fileName: f.fileName,
                      contentType: f.contentType,
                      getLink: () => pipelineApi.fileLink(application.id, f.id, 'APPLICATION_FILE'),
                    },
                  ])
                }
              >
                {t('pipeline:documents.preview')}
              </Button>
            </Stack>
          ))}
        {isActionable && (
          <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1} alignItems={{ sm: 'center' }}>
            <FileUploadField
              label={t('pipeline:shop.uploadPhoto')}
              value={pendingPhoto}
              onChange={setPendingPhoto}
              disabled={uploading}
            />
            <Button
              variant="outlined"
              onClick={handleUploadPhoto}
              disabled={!(pendingPhoto instanceof File) || uploading}
              data-testid="upload-shop-photo"
            >
              {t('pipeline:shop.uploadPhoto')}
            </Button>
          </Stack>
        )}
      </Stack>

      {isActionable && (
        <Stack spacing={1.5}>
          <TextField
            size="small"
            type="date"
            label={t('pipeline:shop.visitDate')}
            value={visitDate}
            onChange={(e) => setVisitDate(e.target.value)}
            InputLabelProps={{ shrink: true }}
          />

          <FormControlLabel
            control={<Checkbox checked={addressVerified} onChange={(e) => setAddressVerified(e.target.checked)} />}
            label={t('pipeline:shop.addressVerified')}
          />
          <FormControlLabel
            control={<Checkbox checked={activityVerified} onChange={(e) => setActivityVerified(e.target.checked)} />}
            label={t('pipeline:shop.activityVerified')}
          />
          <FormControlLabel
            control={<Checkbox checked={existenceVerified} onChange={(e) => setExistenceVerified(e.target.checked)} />}
            label={t('pipeline:shop.existenceVerified')}
          />

          <RadioGroup row value={result} onChange={(e) => setResult(e.target.value as ShopVerificationResult)}>
            <FormControlLabel value="APPROVED" control={<Radio />} label={t('pipeline:shop.resultAPPROVED')} />
            <FormControlLabel value="REJECTED" control={<Radio />} label={t('pipeline:shop.resultREJECTED')} />
          </RadioGroup>

          {result === 'REJECTED' && (
            <FormControl size="small" fullWidth>
              <InputLabel>{t('pipeline:shop.rejectCause')}</InputLabel>
              <Select
                label={t('pipeline:shop.rejectCause')}
                value={rejectCause}
                onChange={(e) => setRejectCause(e.target.value as ShopRejectCause)}
              >
                {REJECT_CAUSES.map((c) => (
                  <MenuItem key={c} value={c}>
                    {t(`pipeline:shop.cause${c}`)}
                  </MenuItem>
                ))}
              </Select>
            </FormControl>
          )}

          <TextField
            size="small"
            label={t('pipeline:shop.remarks')}
            value={remarks}
            onChange={(e) => setRemarks(e.target.value)}
            multiline
            minRows={2}
            required
          />

          <Button
            variant="contained"
            onClick={handleSubmit}
            disabled={submitting || remarks.trim().length < 5}
            data-testid="submit-shop-verification"
          >
            {t('pipeline:shop.submit')}
          </Button>
        </Stack>
      )}

      {shop.rounds.length > 0 && (
        <Stack spacing={1}>
          <Typography variant="caption" color="text.secondary" fontWeight={600}>
            {t('pipeline:shop.rounds')}
          </Typography>
          {shop.rounds.map((r) => (
            <Paper key={r.id} variant="outlined" sx={{ p: 1 }}>
              <Typography variant="caption">
                {t('pipeline:shop.roundLine', {
                  roundNo: r.roundNo,
                  result: r.result,
                  date: r.visitDate,
                  user: r.visitedByName,
                  remarks: r.remarks,
                })}
              </Typography>
            </Paper>
          ))}
        </Stack>
      )}
    </Stack>
  );
}
