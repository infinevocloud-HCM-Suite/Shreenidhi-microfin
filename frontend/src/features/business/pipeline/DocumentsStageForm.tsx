import { useState } from 'react';
import VisibilityIcon from '@mui/icons-material/Visibility';
import {
  Alert,
  Button,
  Chip,
  FormControlLabel,
  Paper,
  Radio,
  RadioGroup,
  Stack,
  TextField,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { useNotify } from '../../../shared/feedback/useNotify';
import { useDocumentPreview } from '../../../shared/files/useDocumentPreview';
import { formatDateTime } from '../../../shared/format';
import { useCan } from '../../core/auth/useCan';
import { pipelineApi } from './pipelineApi';
import type {
  ApplicationFileSource,
  BusinessApplicationDetail,
  ChecklistFileView,
  DocCheckResult,
  DocVerificationResult,
  VerificationSummary,
} from './types';

interface Props {
  application: BusinessApplicationDetail;
  summary: VerificationSummary;
  onUpdated: () => Promise<void>;
  onConflict: () => void;
}

interface FileCheckState {
  result: DocCheckResult;
  remarks: string;
}

export function DocumentsStageForm({ application, summary, onUpdated, onConflict }: Props) {
  const { t } = useTranslation(['pipeline', 'errors']);
  const notify = useNotify();
  const openPreview = useDocumentPreview();
  const canAct = useCan('pipeline.documents.act');
  const isActionable = canAct && application.currentStage === 'DOCUMENTS';

  const [checks, setChecks] = useState<Record<string, FileCheckState>>({});
  const [overallResult, setOverallResult] = useState<DocVerificationResult>('APPROVED');
  const [remarks, setRemarks] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  function fileKey(source: ApplicationFileSource, fileId: number) {
    return `${source}:${fileId}`;
  }

  function handlePreview(file: ChecklistFileView) {
    openPreview([
      {
        id: file.fileId,
        fileName: file.fileName,
        contentType: file.contentType,
        getLink: () => pipelineApi.fileLink(application.id, file.fileId, file.fileSource),
      },
    ]);
  }

  async function handleSubmit() {
    setSubmitting(true);
    setError(null);
    try {
      const checkInputs = summary.checklist.flatMap((item) =>
        item.files.map((f) => {
          const state = checks[fileKey(f.fileSource, f.fileId)];
          return {
            fileSource: f.fileSource,
            fileId: f.fileId,
            result: state?.result ?? ('VERIFIED' as DocCheckResult),
            remarks: state?.remarks?.trim() || undefined,
          };
        })
      );
      await pipelineApi.verifyDocuments(application.id, {
        expectedStage: 'DOCUMENTS',
        version: application.version,
        result: overallResult,
        remarks: remarks.trim() || undefined,
        checks: checkInputs,
      });
      notify.success(t('pipeline:documents.saved'));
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
    <Stack spacing={2} data-testid="documents-stage-form">
      <Typography variant="subtitle1" fontWeight={600}>
        {t('pipeline:documents.title')}
      </Typography>
      {error && <Alert severity="error">{error}</Alert>}

      <Stack spacing={1.5}>
        {summary.checklist.map((item, idx) => (
          <Paper key={`${item.documentType}-${item.guarantorId ?? 'app'}-${idx}`} variant="outlined" sx={{ p: 1.5 }}>
            <Stack spacing={1}>
              <Stack direction="row" justifyContent="space-between" alignItems="center" flexWrap="wrap" gap={1}>
                <Typography variant="body2" fontWeight={600}>
                  {item.documentType} ({item.appliesTo}
                  {item.guarantorName ? ` — ${item.guarantorName}` : ''})
                </Typography>
                <Chip
                  size="small"
                  label={
                    item.satisfied
                      ? t('pipeline:documents.uploaded')
                      : item.mandatory
                        ? t('pipeline:documents.missingMandatory')
                        : t('pipeline:documents.optional')
                  }
                  color={item.satisfied ? 'success' : item.mandatory ? 'error' : 'default'}
                />
              </Stack>

              {item.files.map((f) => {
                const key = fileKey(f.fileSource, f.fileId);
                const state = checks[key] ?? { result: 'VERIFIED' as DocCheckResult, remarks: '' };
                return (
                  <Stack key={key} spacing={1} sx={{ pl: 1, borderLeft: '2px solid', borderColor: 'divider' }}>
                    <Stack direction="row" justifyContent="space-between" alignItems="center" flexWrap="wrap" gap={1}>
                      <Typography variant="body2">{f.fileName}</Typography>
                      <Button
                        size="small"
                        startIcon={<VisibilityIcon />}
                        onClick={() => handlePreview(f)}
                      >
                        {t('pipeline:documents.preview')}
                      </Button>
                    </Stack>
                    {isActionable && (
                      <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1} alignItems={{ sm: 'center' }}>
                        <RadioGroup
                          row
                          value={state.result}
                          onChange={(e) =>
                            setChecks((prev) => ({
                              ...prev,
                              [key]: { ...state, result: e.target.value as DocCheckResult },
                            }))
                          }
                        >
                          <FormControlLabel value="VERIFIED" control={<Radio size="small" />} label={t('pipeline:documents.verified')} />
                          <FormControlLabel value="REJECTED" control={<Radio size="small" />} label={t('pipeline:documents.rejected')} />
                        </RadioGroup>
                        <TextField
                          size="small"
                          label={t('pipeline:documents.remark')}
                          value={state.remarks}
                          onChange={(e) =>
                            setChecks((prev) => ({
                              ...prev,
                              [key]: { ...state, remarks: e.target.value },
                            }))
                          }
                          fullWidth
                        />
                      </Stack>
                    )}
                  </Stack>
                );
              })}
            </Stack>
          </Paper>
        ))}
      </Stack>

      {isActionable && (
        <Stack spacing={1.5} sx={{ pt: 1 }}>
          <RadioGroup
            row
            value={overallResult}
            onChange={(e) => setOverallResult(e.target.value as DocVerificationResult)}
          >
            <FormControlLabel value="APPROVED" control={<Radio />} label={t('pipeline:documents.resultAPPROVED')} />
            <FormControlLabel value="CORRECTION" control={<Radio />} label={t('pipeline:documents.resultCORRECTION')} />
            <FormControlLabel value="REJECTED" control={<Radio />} label={t('pipeline:documents.resultREJECTED')} />
          </RadioGroup>

          <TextField
            label={t('pipeline:documents.remarksLabel')}
            value={remarks}
            onChange={(e) => setRemarks(e.target.value)}
            multiline
            minRows={2}
            fullWidth
          />

          <Button
            variant="contained"
            onClick={handleSubmit}
            disabled={submitting}
            data-testid="submit-documents-verify"
          >
            {t('pipeline:documents.submit')}
          </Button>
        </Stack>
      )}

      {summary.documentRounds.length > 0 && (
        <Stack spacing={1} data-testid="documents-rounds-list">
          <Typography variant="caption" color="text.secondary" fontWeight={600}>
            {t('pipeline:documents.rounds')}
          </Typography>
          {summary.documentRounds.map((r) => (
            <Paper key={r.id} variant="outlined" sx={{ p: 1 }}>
              <Typography variant="caption">
                {t('pipeline:documents.roundLine', {
                  roundNo: r.roundNo,
                  result: r.result,
                  date: formatDateTime(r.verifiedAt),
                  user: r.verifiedByName,
                })}
                {r.remarks ? `: ${r.remarks}` : ''}
              </Typography>
            </Paper>
          ))}
        </Stack>
      )}
    </Stack>
  );
}
