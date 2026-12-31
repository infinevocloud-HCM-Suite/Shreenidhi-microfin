import { Alert, Stack, Typography } from '@mui/material';
import { useTranslation } from 'react-i18next';
import { useSelector } from 'react-redux';
import { useSearchParams } from 'react-router';
import type { RootState } from '../../../app/store';
import { CentreSelectorPanel } from './CentreSelectorPanel';
import { CentreSheetView } from './CentreSheetView';

export function CentreCollectionPage() {
  const { t } = useTranslation(['centreCollection']);
  const workspace = useSelector((state: RootState) => state.auth.workspace);
  const [searchParams, setSearchParams] = useSearchParams();

  const rawCentreId = searchParams.get('centreId');
  const parsedId = rawCentreId ? Number.parseInt(rawCentreId, 10) : NaN;
  const selectedCentreId = Number.isFinite(parsedId) && parsedId > 0 ? parsedId : null;

  const selectCentre = (centreId: number) => {
    const next = new URLSearchParams(searchParams.toString());
    next.set('centreId', String(centreId));
    setSearchParams(next, { replace: false });
  };

  const clearCentre = () => {
    const next = new URLSearchParams(searchParams.toString());
    next.delete('centreId');
    setSearchParams(next, { replace: false });
  };

  return (
    <Stack spacing={2.5} data-testid="centre-collection-page">
      <div>
        <Typography variant="h5" fontWeight={700}>
          {t('centreCollection:title')}
        </Typography>
        <Typography variant="body2" color="text.secondary">
          {t('centreCollection:subtitle')}
        </Typography>
      </div>

      {workspace && workspace !== 'GROUP' ? (
        <Alert severity="warning" data-testid="centre-workspace-warning">
          {t('centreCollection:workspaceNotice')}
        </Alert>
      ) : selectedCentreId !== null ? (
        <CentreSheetView centreId={selectedCentreId} onBack={clearCentre} />
      ) : (
        <CentreSelectorPanel onSelectCentre={selectCentre} />
      )}
    </Stack>
  );
}
