import { Box, Button, Card, CardContent, Container, Typography } from '@mui/material';
import { useTranslation } from 'react-i18next';
import { useNavigate } from 'react-router';

export function NotFoundPage() {
  const { t } = useTranslation(['shell']);
  const navigate = useNavigate();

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
              {t('shell:notFound.title')}
            </Typography>
            <Typography variant="body1" color="text.secondary" sx={{ mb: 3 }}>
              {t('shell:notFound.message')}
            </Typography>
            <Button variant="contained" onClick={() => navigate('/app')}>
              {t('shell:notFound.backHome')}
            </Button>
          </CardContent>
        </Card>
      </Container>
    </Box>
  );
}
