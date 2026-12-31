import { useState } from 'react';
import VisibilityIcon from '@mui/icons-material/Visibility';
import {
  Alert,
  Box,
  Button,
  Chip,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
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
import { useCan } from '../../core/auth/useCan';
import { groupPipelineApi } from './groupPipelineApi';
import type { GroupApplicationDetail, GroupDocAction, GroupDocStatus, GroupDocumentView } from './types';

interface GroupDocumentsStageFormProps {
  application: GroupApplicationDetail;
  onUpdated: (app: GroupApplicationDetail) => void;
}

export function GroupDocumentsStageForm({
  application,
  onUpdated,
}: GroupDocumentsStageFormProps) {
  const { t } = useTranslation(['pipeline', 'errors']);
  const notify = useNotify();
  const canAct = useCan('pipeline.documents.act');
  const openPreview = useDocumentPreview();

  const actionable =
    canAct && application.currentStage === 'DOCUMENTS' && application.status === 'IN_PROGRESS';

  const [openedFiles, setOpenedFiles] = useState<Record<number, boolean>>(() => {
    const initial: Record<number, boolean> = {};
    for (const d of application.documents) {
      if (d.viewedByMe) initial[d.memberFileId] = true;
    }
    return initial;
  });

  const [decisions, setDecisions] = useState<Record<number, GroupDocStatus>>(() => {
    const initial: Record<number, GroupDocStatus> = {};
    for (const d of application.documents) {
      initial[d.memberFileId] = d.verificationStatus;
    }
    return initial;
  });
  const [fileRemarks, setFileRemarks] = useState<Record<number, string>>(() => {
    const initial: Record<number, string> = {};
    for (const d of application.documents) {
      if (d.remarks) initial[d.memberFileId] = d.remarks;
    }
    return initial;
  });

  const [stageRemarks, setStageRemarks] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [mustOpenPopup, setMustOpenPopup] = useState(false);

  async function handleOpenFile(doc: GroupDocumentView) {
    setError(null);
    try {
      const link = await groupPipelineApi.fileLink(application.id, doc.memberFileId);
      setOpenedFiles((prev) => ({ ...prev, [doc.memberFileId]: true }));
      openPreview([
        {
          id: doc.memberFileId,
          fileName: doc.fileName,
          contentType: doc.contentType,
          getLink: async () => link,
        },
      ]);
    } catch (err) {
      setError(resolveErrorMessage(toApiError(err), t));
    }
  }

  function handleDecisionChange(memberFileId: number, nextStatus: GroupDocStatus) {
    if (nextStatus === 'OK' && !openedFiles[memberFileId]) {
      setMustOpenPopup(true);
      return;
    }
    setDecisions((prev) => ({ ...prev, [memberFileId]: nextStatus }));
  }

  async function handleSubmit(action: GroupDocAction) {
    setError(null);
    if (action === 'APPROVE') {
      const anyUnopened = application.documents
        .filter((d) => d.active)
        .some((d) => !openedFiles[d.memberFileId]);
      if (anyUnopened) {
        setMustOpenPopup(true);
        return;
      }
    }
    setSubmitting(true);
    try {
      const updated = await groupPipelineApi.verifyDocuments(application.id, {
        action,
        checks: application.documents
          .filter((d) => d.active)
          .map((d) => ({
            memberFileId: d.memberFileId,
            status: decisions[d.memberFileId] ?? d.verificationStatus,
            remarks: fileRemarks[d.memberFileId] ?? null,
          })),
        remarks: stageRemarks.trim() || null,
      });
      notify.success(t('pipeline:group.docsSaved'));
      onUpdated(updated);
    } catch (err) {
      setError(resolveErrorMessage(toApiError(err), t));
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <Stack spacing={2}>
      {error && <Alert severity="error">{error}</Alert>}

      {application.documents.map((doc) => {
        const isOpened = Boolean(openedFiles[doc.memberFileId]);
        const status = decisions[doc.memberFileId] ?? doc.verificationStatus;
        return (
          <Paper key={doc.memberFileId} variant="outlined" sx={{ p: 1.5 }}>
            <Stack spacing={1}>
              <Stack direction="row" justifyContent="space-between" alignItems="center" flexWrap="wrap" gap={1}>
                <Stack direction="row" spacing={1} alignItems="center" flexWrap="wrap">
                  <Chip size="small" label={doc.appliesTo} />
                  <Typography variant="subtitle2">
                    {doc.fileType} — {doc.fileName}
                  </Typography>
                  {!doc.active && (
                    <Chip size="small" color="default" label={t('pipeline:group.removedFile')} />
                  )}
                  {doc.active &&
                    (isOpened ? (
                      <Chip size="small" color="success" label={t('pipeline:group.opened')} />
                    ) : (
                      <Chip size="small" color="warning" label={t('pipeline:group.notOpened')} />
                    ))}
                </Stack>
                {doc.active && (
                  <Button
                    size="small"
                    variant="outlined"
                    startIcon={<VisibilityIcon />}
                    onClick={() => handleOpenFile(doc)}
                  >
                    {t('pipeline:group.openFile')}
                  </Button>
                )}
              </Stack>

              {actionable && doc.active ? (
                <>
                  <RadioGroup
                    row
                    value={status}
                    onChange={(e) =>
                      handleDecisionChange(doc.memberFileId, e.target.value as GroupDocStatus)
                    }
                  >
                    <FormControlLabel
                      value="PENDING"
                      control={<Radio size="small" />}
                      label={t('pipeline:group.docStatus.PENDING')}
                    />
                    <Box
                      component="span"
                      onClick={() => {
                        if (!isOpened) setMustOpenPopup(true);
                      }}
                    >
                      <FormControlLabel
                        value="OK"
                        control={<Radio size="small" disabled={!isOpened} />}
                        label={t('pipeline:group.docStatus.OK')}
                      />
                    </Box>
                    <FormControlLabel
                      value="REJECTED"
                      control={<Radio size="small" />}
                      label={t('pipeline:group.docStatus.REJECTED')}
                    />
                  </RadioGroup>
                  {status === 'REJECTED' && (
                    <TextField
                      size="small"
                      fullWidth
                      required
                      label={t('pipeline:group.fileRemarks')}
                      value={fileRemarks[doc.memberFileId] ?? ''}
                      onChange={(e) =>
                        setFileRemarks((prev) => ({ ...prev, [doc.memberFileId]: e.target.value }))
                      }
                    />
                  )}
                </>
              ) : (
                <Typography variant="body2" color="text.secondary">
                  {t('pipeline:group.docStatusLine', {
                    status: t(`pipeline:group.docStatus.${doc.verificationStatus}`),
                    remarks: doc.remarks ? ` — ${doc.remarks}` : '',
                  })}
                </Typography>
              )}
            </Stack>
          </Paper>
        );
      })}

      {actionable && (
        <Stack spacing={1.5}>
          <TextField
            size="small"
            fullWidth
            multiline
            minRows={2}
            label={t('pipeline:group.stageRemarks')}
            value={stageRemarks}
            onChange={(e) => setStageRemarks(e.target.value)}
          />
          <Stack direction="row" spacing={1} flexWrap="wrap">
            <Button
              variant="contained"
              disabled={submitting}
              onClick={() => handleSubmit('APPROVE')}
            >
              {t('pipeline:group.approveDocs')}
            </Button>
            <Button
              variant="outlined"
              color="warning"
              disabled={submitting}
              onClick={() => handleSubmit('SEND_BACK')}
            >
              {t('pipeline:drawer.sendBack')}
            </Button>
            <Button
              variant="outlined"
              color="error"
              disabled={submitting}
              onClick={() => handleSubmit('REJECT')}
            >
              {t('pipeline:drawer.reject')}
            </Button>
          </Stack>
        </Stack>
      )}

      <Dialog open={mustOpenPopup} onClose={() => setMustOpenPopup(false)}>
        <DialogTitle>{t('pipeline:group.mustOpenTitle')}</DialogTitle>
        <DialogContent>
          <Typography>{t('pipeline:group.mustOpenBody')}</Typography>
        </DialogContent>
        <DialogActions>
          <Button variant="contained" onClick={() => setMustOpenPopup(false)}>
            {t('pipeline:group.ok')}
          </Button>
        </DialogActions>
      </Dialog>
    </Stack>
  );
}
