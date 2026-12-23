import { Box, Button, Card, CardContent, Container, Typography } from '@mui/material';
import { useTranslation } from 'react-i18next';
import { UPDATE_REQUIRED_STORAGE_KEY } from '../../../shared/api/client';

interface UpdateRequiredState {
  minVersionCode: number | null;
  downloadUrl: string;
}

function readUpdateState(): UpdateRequiredState {
  if (typeof sessionStorage !== 'undefined') {
    const raw = sessionStorage.getItem(UPDATE_REQUIRED_STORAGE_KEY);
    if (raw) {
      try {
        const parsed = JSON.parse(raw) as Partial<UpdateRequiredState>;
        return {
          minVersionCode: typeof parsed.minVersionCode === 'number' ? parsed.minVersionCode : null,
          downloadUrl: typeof parsed.downloadUrl === 'string' ? parsed.downloadUrl : '',
        };
      } catch {
        // fall through to the default below
      }
    }
  }
  return { minVersionCode: null, downloadUrl: '' };
}

/**
 * Public page shown when the server answered 426 APP_UPDATE_REQUIRED (T-30 rule 24). The session is
 * already cleared by the API client; the button opens the 426 body's downloadUrl (Capacitor opens
 * other hosts in the phone's browser).
 */
export function UpdateRequiredPage() {
  const { t } = useTranslation(['app']);
  const { downloadUrl } = readUpdateState();

  return (
    <Box
      sx={{
        minHeight: '100vh',
        display: 'flex',
        alignItems: 'center',
        bgcolor: 'background.default',
        py: 4,
      }}
    >
      <Container maxWidth="sm">
        <Card>
          <CardContent sx={{ p: 3, textAlign: 'center' }}>
            <Typography variant="h5" component="h1" gutterBottom>
              {t('app:update.title')}
            </Typography>
            <Typography variant="body1" color="text.secondary" sx={{ mb: 1 }}>
              {t('app:update.body')}
            </Typography>
            <Typography variant="body2" color="text.secondary" sx={{ mb: 3 }}>
              {t('app:update.stillOld')}
            </Typography>
            {downloadUrl ? (
              <Button variant="contained" size="large" href={downloadUrl}>
                {t('app:update.download')}
              </Button>
            ) : null}
          </CardContent>
        </Card>
      </Container>
    </Box>
  );
}
