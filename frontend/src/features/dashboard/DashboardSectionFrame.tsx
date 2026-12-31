import type { ReactNode } from 'react';
import { Alert, Box, Button, Grid, Skeleton, Stack, Typography } from '@mui/material';
import { useTranslation } from 'react-i18next';
import type { ApiError } from '../../shared/api/types';
import { resolveErrorMessage } from '../../shared/api/errorMessage';
import { isSectionForbidden } from './dashboardApi';

export interface DashboardSectionFrameProps {
  title: string;
  headerAction?: ReactNode;
  loading: boolean;
  error: ApiError | null;
  scopeEmpty: boolean;
  scopeEmptyMessage: string;
  /** Shown instead of the cards when the section cannot load (e.g. invalid custom range). */
  notice?: string;
  skeletonCount?: number;
  onRetry: () => void;
  testId: string;
  children: ReactNode;
}

export function DashboardSectionFrame({
  title,
  headerAction,
  loading,
  error,
  scopeEmpty,
  scopeEmptyMessage,
  notice,
  skeletonCount = 4,
  onRetry,
  testId,
  children,
}: DashboardSectionFrameProps) {
  const { t } = useTranslation(['dashboard', 'errors']);

  if (isSectionForbidden(error)) {
    return null;
  }

  return (
    <Box component="section" data-testid={testId}>
      <Stack direction="row" justifyContent="space-between" alignItems="center" sx={{ mb: 1.5 }}>
        <Typography variant="h6" fontWeight={700}>
          {title}
        </Typography>
        {headerAction ?? null}
      </Stack>

      {notice ? (
        <Alert severity="info" role="status" data-testid={`${testId}-notice`}>{notice}</Alert>
      ) : error ? (
        <Alert
          severity="error"
          action={
            <Button
              color="inherit"
              size="small"
              onClick={onRetry}
              sx={{ minHeight: 44 }}
              data-testid={`${testId}-retry`}
            >
              {t('dashboard:retry')}
            </Button>
          }
        >
          {resolveErrorMessage(error, t)}
        </Alert>
      ) : loading ? (
        <Grid container spacing={2}>
          {Array.from({ length: skeletonCount }).map((_, idx) => (
            <Grid key={idx} size={{ xs: 6, sm: 6, md: 3 }}>
              <Skeleton variant="rounded" height={96} data-testid={`${testId}-skeleton`} />
            </Grid>
          ))}
        </Grid>
      ) : scopeEmpty ? (
        <Alert severity="info" role="status">{scopeEmptyMessage}</Alert>
      ) : (
        <Grid container spacing={2}>
          {children}
        </Grid>
      )}
    </Box>
  );
}
