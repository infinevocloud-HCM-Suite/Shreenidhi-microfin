import { Button, Card, CardContent, Chip, Grid, Stack, Typography } from '@mui/material';
import { useTranslation } from 'react-i18next';
import { useSelector } from 'react-redux';
import type { RootState } from '../../../app/store';
import { apiClient } from '../../../shared/api/client';
import { formatDate, formatMoney } from '../../../shared/format';

const SAMPLE_AMOUNT = '100000.50';
const SAMPLE_DATE = '2026-12-31';

export function HomePage() {
  const { t } = useTranslation(['common', 'shell']);
  const auth = useSelector((state: RootState) => state.auth);

  const displayName = auth.user?.displayName ?? '';
  const workspaceText = auth.workspace ? t(`common:workspaces.${auth.workspace}`) : '—';

  async function handlePing() {
    try {
      await apiClient.get('/test/ping');
    } catch {
      // Handled by apiClient interceptors
    }
  }

  return (
    <Grid container spacing={2}>
      <Grid size={{ xs: 12 }}>
        <Card>
          <CardContent>
            <Typography variant="h5" component="h1" gutterBottom>
              {t('shell:home.greeting', { name: displayName })}
            </Typography>
            <Typography variant="body2" color="text.secondary" sx={{ mb: 2 }}>
              {t('shell:home.placeholderNote')}
            </Typography>
            <Stack direction="row" spacing={2} alignItems="center" flexWrap="wrap">
              <Typography variant="body2" component="div">
                {t('shell:home.workspaceLabel')}:{' '}
                <Chip label={workspaceText} size="small" color="primary" />
              </Typography>
              <Button
                size="small"
                variant="outlined"
                data-testid="ping-button"
                onClick={() => void handlePing()}
              >
                {t('shell:home.checkConnection')}
              </Button>
            </Stack>
          </CardContent>
        </Card>
      </Grid>

      <Grid size={{ xs: 12, sm: 6 }}>
        <Card>
          <CardContent>
            <Typography variant="body2" color="text.secondary">
              {t('shell:home.sampleAmountLabel')}
            </Typography>
            <Typography variant="h5" data-testid="sample-amount">
              {formatMoney(SAMPLE_AMOUNT)}
            </Typography>
          </CardContent>
        </Card>
      </Grid>

      <Grid size={{ xs: 12, sm: 6 }}>
        <Card>
          <CardContent>
            <Typography variant="body2" color="text.secondary">
              {t('shell:home.sampleDateLabel')}
            </Typography>
            <Typography variant="h5" data-testid="sample-date">
              {formatDate(SAMPLE_DATE)}
            </Typography>
          </CardContent>
        </Card>
      </Grid>
    </Grid>
  );
}
