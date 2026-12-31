import { useMemo, useState } from 'react';
import RefreshIcon from '@mui/icons-material/Refresh';
import { Alert, Button, Card, CardContent, Chip, Stack, Typography } from '@mui/material';
import { useTranslation } from 'react-i18next';
import { useSelector } from 'react-redux';
import { Link as RouterLink, useSearchParams } from 'react-router';
import { APP_ROUTES } from '../../app/appRoutes';
import type { RootState } from '../../app/store';
import type { MenuNode } from '../../shared/api/types';
import { applyFilterPatch } from '../../shared/filters/useFilterParams';
import { useMyBranches } from '../../shared/filters/useMyBranches';
import { APP_TIMEZONE, dayjs } from '../../shared/format';
import { useCan } from '../core/auth/useCan';
import { CollectionSection } from './CollectionSection';
import { DashboardFilters, type DashboardPeriodPreset } from './DashboardFilters';
import { PipelineSection } from './PipelineSection';
import { PortfolioSection } from './PortfolioSection';

function parsePeriod(raw: string | null): DashboardPeriodPreset {
  if (raw === 'month' || raw === 'custom') return raw;
  return 'today';
}

function parseBranchId(raw: string | null): number | undefined {
  if (!raw || !raw.trim()) return undefined;
  const n = Number(raw.trim());
  return Number.isInteger(n) && n > 0 ? n : undefined;
}

export function DashboardPage() {
  const { t } = useTranslation(['common', 'shell', 'dashboard']);
  const auth = useSelector((state: RootState) => state.auth);
  const menuView = useSelector((state: RootState) => state.menu.view);
  const [searchParams, setSearchParams] = useSearchParams();
  const [refreshTick, setRefreshTick] = useState(0);
  const [asOfTimestamp, setAsOfTimestamp] = useState(() =>
    dayjs().tz(APP_TIMEZONE).format('DD-MM-YYYY HH:mm'),
  );

  const canPortfolio = useCan('dashboard.portfolio.view');
  const canCollection = useCan('dashboard.collection.view');
  const canPipeline = useCan('dashboard.pipeline.view');
  const anySectionVisible = canPortfolio || canCollection || canPipeline;

  const portfolioBranches = useMyBranches('dashboard.portfolio.view', canPortfolio);
  const collectionBranches = useMyBranches('dashboard.collection.view', canCollection);
  const pipelineBranches = useMyBranches('dashboard.pipeline.view', canPipeline);

  const multiBranchSource = [collectionBranches, pipelineBranches, portfolioBranches].find(
    (b) => b.scope === 'ALL' || (b.scope === 'BRANCH' && b.branches.length >= 2),
  );
  const showBranchPicker = Boolean(multiBranchSource);
  const branches = multiBranchSource?.branches ?? [];

  const period = parsePeriod(searchParams.get('period'));
  const rawFrom = searchParams.get('from');
  const rawTo = searchParams.get('to');
  const rawBranchId = searchParams.get('branchId');
  const branchId = parseBranchId(rawBranchId);

  const today = dayjs().tz(APP_TIMEZONE).startOf('day');
  const todayIso = today.format('YYYY-MM-DD');
  const monthStartIso = today.startOf('month').format('YYYY-MM-DD');

  const isCustomValid = useMemo(() => {
    if (period !== 'custom') return true;
    if (!rawFrom || !rawTo) return false;
    const f = dayjs.tz(rawFrom, APP_TIMEZONE);
    const tEnd = dayjs.tz(rawTo, APP_TIMEZONE);
    if (!f.isValid() || !tEnd.isValid()) return false;
    if (tEnd.isAfter(today, 'day')) return false;
    if (f.isAfter(tEnd, 'day')) return false;
    return tEnd.diff(f, 'day') + 1 <= 366;
  }, [period, rawFrom, rawTo, today]);

  const resolvedRange = useMemo<{ from?: string; to?: string }>(() => {
    if (period === 'month') {
      return { from: monthStartIso, to: todayIso };
    }
    if (period === 'custom' && rawFrom && rawTo && isCustomValid) {
      return { from: rawFrom, to: rawTo };
    }
    return {};
  }, [period, monthStartIso, todayIso, rawFrom, rawTo, isCustomValid]);

  function handlePeriodChange(next: DashboardPeriodPreset) {
    if (next === 'today') {
      setSearchParams(
        applyFilterPatch(searchParams, { period: 'today', from: null, to: null }),
        { replace: true },
      );
      return;
    }
    if (next === 'month') {
      setSearchParams(
        applyFilterPatch(searchParams, { period: 'month', from: null, to: null }),
        { replace: true },
      );
      return;
    }
    setSearchParams(
      applyFilterPatch(searchParams, {
        period: 'custom',
        from: rawFrom ?? monthStartIso,
        to: rawTo ?? todayIso,
      }),
      { replace: true },
    );
  }

  function handleCustomDatesChange(from: string | null, to: string | null) {
    setSearchParams(
      applyFilterPatch(searchParams, { period: 'custom', from, to }),
      { replace: true },
    );
  }

  function handleBranchChange(nextBranchId: string | null) {
    setSearchParams(
      applyFilterPatch(searchParams, { branchId: nextBranchId }),
      { replace: true },
    );
  }

  function handleRefresh() {
    setAsOfTimestamp(dayjs().tz(APP_TIMEZONE).format('DD-MM-YYYY HH:mm'));
    setRefreshTick((n) => n + 1);
  }

  const displayName = auth.user?.displayName ?? '';
  const workspaceText = auth.workspace ? t(`common:workspaces.${auth.workspace}`) : '—';

  const permittedLandingRoutes = useMemo(() => {
    if (anySectionVisible) return [];
    const menuByPath = new Map<string, { labelKey: string; label: string }>();
    const walk = (nodes: MenuNode[]) => {
      for (const node of nodes) {
        if (node.path) menuByPath.set(node.path, { labelKey: node.labelKey, label: node.label });
        if (node.children.length > 0) walk(node.children);
      }
    };
    walk(menuView?.items ?? []);
    return APP_ROUTES.filter(
      (entry) =>
        entry.fallbackLanding &&
        entry.path !== '/app/home' &&
        auth.actions.includes(entry.requiredAction),
    ).map((entry) => {
      const slug = entry.path.replace(/^\/app\//, '');
      const menuItem = menuByPath.get(entry.path);
      const label = menuItem
        ? t(`shell:${menuItem.labelKey}`, { defaultValue: menuItem.label })
        : t(`shell:menu.${slug.split('/').pop() ?? slug}`, { defaultValue: slug });
      return { path: entry.path, label };
    });
  }, [anySectionVisible, auth.actions, menuView, t]);

  return (
    <Stack spacing={3} data-testid="dashboard-page">
      <Card variant="outlined">
        <CardContent>
          <Stack
            direction={{ xs: 'column', sm: 'row' }}
            justifyContent="space-between"
            alignItems={{ xs: 'flex-start', sm: 'center' }}
            spacing={2}
          >
            <Stack spacing={1}>
              <Typography variant="h5" component="h1" fontWeight={700}>
                {t('shell:home.greeting', { name: displayName })}
              </Typography>
              <Stack direction="row" spacing={1.5} alignItems="center" flexWrap="wrap">
                <Typography variant="body2" component="div">
                  {t('shell:home.workspaceLabel')}:{' '}
                  <Chip label={workspaceText} size="small" color="primary" />
                </Typography>
                <Typography
                  variant="body2"
                  color="text.secondary"
                  data-testid="dashboard-as-of"
                >
                  {t('dashboard:asOf', { datetime: asOfTimestamp })}
                </Typography>
              </Stack>
            </Stack>

            {anySectionVisible ? (
              <Button
                variant="outlined"
                startIcon={<RefreshIcon />}
                onClick={handleRefresh}
                sx={{ minHeight: 44 }}
                data-testid="dashboard-refresh-button"
              >
                {t('dashboard:refresh')}
              </Button>
            ) : null}
          </Stack>
        </CardContent>
      </Card>

      {!anySectionVisible ? (
        <Stack spacing={2}>
          <Alert severity="info" role="status" data-testid="dashboard-no-sections">
            {t('dashboard:noSections')}
          </Alert>
          {permittedLandingRoutes.length > 0 ? (
            <Stack direction="row" spacing={1} flexWrap="wrap">
              <Typography variant="body2" color="text.secondary" sx={{ alignSelf: 'center' }}>
                {t('dashboard:availableScreens')}:
              </Typography>
              {permittedLandingRoutes.map((route) => (
                <Button
                  key={route.path}
                  component={RouterLink}
                  to={route.path}
                  size="small"
                  variant="outlined"
                  sx={{ minHeight: 44 }}
                >
                  {route.label}
                </Button>
              ))}
            </Stack>
          ) : null}
        </Stack>
      ) : (
        <>
          <DashboardFilters
            showPeriod={canCollection || canPipeline}
            showBranch={showBranchPicker}
            period={period}
            fromValue={rawFrom ?? (period === 'month' ? monthStartIso : todayIso)}
            toValue={rawTo ?? todayIso}
            branchIdValue={rawBranchId}
            branches={branches}
            onPeriodChange={handlePeriodChange}
            onCustomDatesChange={handleCustomDatesChange}
            onBranchChange={handleBranchChange}
          />

          {canPortfolio ? (
            <PortfolioSection
              key={`portfolio-${auth.workspace ?? 'none'}-${refreshTick}`}
              branchId={branchId}
            />
          ) : null}

          {canCollection ? (
            <CollectionSection
              key={`collection-${auth.workspace ?? 'none'}-${refreshTick}`}
              from={resolvedRange.from}
              to={resolvedRange.to}
              branchId={branchId}
              enabled={isCustomValid}
            />
          ) : null}

          {canPipeline ? (
            <PipelineSection
              key={`pipeline-${auth.workspace ?? 'none'}-${refreshTick}`}
              from={resolvedRange.from}
              to={resolvedRange.to}
              branchId={branchId}
              enabled={isCustomValid}
            />
          ) : null}
        </>
      )}
    </Stack>
  );
}
