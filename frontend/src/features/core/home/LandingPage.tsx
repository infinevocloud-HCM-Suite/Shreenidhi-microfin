import {
  AppBar,
  Box,
  Button,
  Card,
  CardContent,
  Chip,
  Container,
  Grid,
  Stack,
  Toolbar,
  Typography,
} from '@mui/material';
import DownloadIcon from '@mui/icons-material/Download';
import LoginIcon from '@mui/icons-material/Login';
import { useTranslation } from 'react-i18next';
import { Link as RouterLink } from 'react-router';

const APK_DOWNLOAD_HREF = '/downloads/shreenidhi-finance.apk';

/** Public landing page rendered at `/` in browser sessions (T-57 rules 1–5). */
export function LandingPage() {
  const { t } = useTranslation(['app']);

  const highlights = [
    {
      title: t('app:landing.highlights.businessTitle'),
      body: t('app:landing.highlights.businessBody'),
    },
    {
      title: t('app:landing.highlights.collectionsTitle'),
      body: t('app:landing.highlights.collectionsBody'),
    },
    {
      title: t('app:landing.highlights.mobileTitle'),
      body: t('app:landing.highlights.mobileBody'),
    },
  ];

  return (
    <Box
      sx={{
        minHeight: '100vh',
        display: 'flex',
        flexDirection: 'column',
        bgcolor: 'background.default',
      }}
    >
      <AppBar position="static" color="primary" elevation={1}>
        <Toolbar sx={{ px: { xs: 2, sm: 4 } }}>
          <Typography variant="h6" component="span" fontWeight={700}>
            {t('app:landing.brand')}
          </Typography>
        </Toolbar>
      </AppBar>

      <Box component="main" sx={{ flexGrow: 1, py: { xs: 5, md: 9 } }}>
        <Container maxWidth="md">
          <Stack spacing={3} alignItems="flex-start">
            <Chip label={t('app:landing.badge')} color="secondary" size="small" />
            <Typography
              variant="h3"
              component="h1"
              fontWeight={700}
              sx={{ fontSize: { xs: '2rem', sm: '2.75rem' }, lineHeight: 1.2 }}
            >
              {t('app:landing.heroTitle')}
            </Typography>
            <Typography
              variant="h6"
              component="p"
              color="text.secondary"
              fontWeight={400}
              sx={{ maxWidth: 680, fontSize: { xs: '1rem', sm: '1.15rem' } }}
            >
              {t('app:landing.heroSubtitle')}
            </Typography>

            <Stack
              direction={{ xs: 'column', sm: 'row' }}
              spacing={2}
              sx={{ width: { xs: '100%', sm: 'auto' }, pt: 1 }}
            >
              <Button
                component={RouterLink}
                to="/login"
                variant="contained"
                color="primary"
                size="large"
                startIcon={<LoginIcon />}
                fullWidth
                sx={{ minWidth: { sm: 170 } }}
              >
                {t('app:landing.login')}
              </Button>
              <Button
                component="a"
                href={APK_DOWNLOAD_HREF}
                variant="outlined"
                color="primary"
                size="large"
                startIcon={<DownloadIcon />}
                fullWidth
                sx={{ minWidth: { sm: 200 } }}
              >
                {t('app:landing.downloadApp')}
              </Button>
            </Stack>
          </Stack>

          <Grid container spacing={2.5} sx={{ mt: { xs: 5, md: 7 } }}>
            {highlights.map((item) => (
              <Grid key={item.title} size={{ xs: 12, md: 4 }}>
                <Card sx={{ height: '100%' }}>
                  <CardContent>
                    <Typography variant="subtitle1" component="h2" fontWeight={600} gutterBottom>
                      {item.title}
                    </Typography>
                    <Typography variant="body2" color="text.secondary">
                      {item.body}
                    </Typography>
                  </CardContent>
                </Card>
              </Grid>
            ))}
          </Grid>
        </Container>
      </Box>

      <Box
        component="footer"
        sx={{
          py: 2.5,
          px: 2,
          borderTop: 1,
          borderColor: 'divider',
          bgcolor: 'background.paper',
        }}
      >
        <Container maxWidth="md">
          <Typography variant="body2" color="text.secondary" textAlign="center">
            {t('app:landing.footer')}
          </Typography>
        </Container>
      </Box>
    </Box>
  );
}
