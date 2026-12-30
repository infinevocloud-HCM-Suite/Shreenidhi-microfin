import { useState } from 'react';
import DownloadIcon from '@mui/icons-material/Download';
import PictureAsPdfIcon from '@mui/icons-material/PictureAsPdf';
import { Button, Stack } from '@mui/material';
import { useTranslation } from 'react-i18next';
import { toApiError } from '../../shared/api/client';
import { resolveErrorMessage } from '../../shared/api/errorMessage';
import { useNotify } from '../../shared/feedback/useNotify';
import { Can } from '../core/auth/Can';
import type { ExportFormat } from './reportsApi';

interface ReportExportButtonsProps {
  onExport: (format: ExportFormat) => Promise<void>;
  disabled?: boolean;
  action?: string;
  testIdPrefix?: string;
}

export function ReportExportButtons({
  onExport,
  disabled = false,
  action = 'report.export',
  testIdPrefix,
}: ReportExportButtonsProps) {
  const { t } = useTranslation(['reports', 'errors']);
  const notify = useNotify();
  const [busy, setBusy] = useState<ExportFormat | null>(null);

  async function handleExport(format: ExportFormat) {
    setBusy(format);
    try {
      await onExport(format);
    } catch (err) {
      const apiErr = toApiError(err);
      notify.error(resolveErrorMessage(apiErr, t));
    } finally {
      setBusy(null);
    }
  }

  return (
    <Can action={action}>
      <Stack direction="row" spacing={1}>
        <Button
          size="small"
          variant="outlined"
          startIcon={<DownloadIcon />}
          disabled={disabled || busy !== null}
          onClick={() => void handleExport('XLSX')}
          data-testid={testIdPrefix ? `${testIdPrefix}-xlsx` : 'export-xlsx-btn'}
        >
          {busy === 'XLSX' ? t('reports:common.exporting') : t('reports:common.exportXlsx')}
        </Button>
        <Button
          size="small"
          variant="outlined"
          startIcon={<PictureAsPdfIcon />}
          disabled={disabled || busy !== null}
          onClick={() => void handleExport('PDF')}
          data-testid={testIdPrefix ? `${testIdPrefix}-pdf` : 'export-pdf-btn'}
        >
          {busy === 'PDF' ? t('reports:common.exporting') : t('reports:common.exportPdf')}
        </Button>
      </Stack>
    </Can>
  );
}

