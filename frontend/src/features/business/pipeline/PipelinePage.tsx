import { useCallback, useEffect, useMemo, useState } from 'react';
import AddIcon from '@mui/icons-material/Add';
import {
  Alert,
  Box,
  Button,
  Card,
  CardActionArea,
  CardContent,
  Chip,
  LinearProgress,
  Paper,
  Stack,
  Tab,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TablePagination,
  TableRow,
  Tabs,
  Typography,
  useMediaQuery,
  useTheme,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { useSearchParams } from 'react-router';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { FilterBar } from '../../../shared/filters/FilterBar';
import type { FilterField } from '../../../shared/filters/types';
import { useFilterParams } from '../../../shared/filters/useFilterParams';
import { useMyBranches } from '../../../shared/filters/useMyBranches';
import { formatDate, formatMoney } from '../../../shared/format';
import { useSelector } from 'react-redux';
import type { RootState } from '../../../app/store';
import { Can } from '../../core/auth/Can';
import { GroupPipelineView } from '../../group/pipeline/GroupPipelineView';
import { ApplicationDetailDrawer } from './ApplicationDetailDrawer';
import { ApplyStageForm } from './ApplyStageForm';
import { pipelineApi } from './pipelineApi';
import type {
  ApplicationStatus,
  BusinessApplicationDetail,
  BusinessApplicationListRow,
  StageInfo,
  StageStatus,
} from './types';

export function PipelinePage() {
  const workspace = useSelector((s: RootState) => s.auth.workspace);
  if (workspace === 'GROUP') {
    return <GroupPipelineView />;
  }
  return <BusinessPipelineView />;
}

function BusinessPipelineView() {
  const { t } = useTranslation(['pipeline', 'errors']);
  const theme = useTheme();
  const isPhone = useMediaQuery(theme.breakpoints.down('md'));
  const [searchParams, setSearchParams] = useSearchParams();

  const { scope } = useMyBranches('pipeline.application.view', true);
  const [stages, setStages] = useState<StageInfo[]>([]);
  const [stagesError, setStagesError] = useState<string | null>(null);

  useEffect(() => {
    pipelineApi
      .stages()
      .then((list) => setStages([...list].sort((a, b) => a.sortOrder - b.sortOrder)))
      .catch((err) => setStagesError(resolveErrorMessage(toApiError(err), t)));
  }, [t]);

  const tabParam = searchParams.get('tab');
  const activeTab = useMemo(() => {
    if (tabParam) return tabParam;
    return stages[0]?.code ?? 'APPLY';
  }, [tabParam, stages]);

  const tabsValue = useMemo(() => {
    if (activeTab === 'ALL' || stages.some((s) => s.code === activeTab)) {
      return activeTab;
    }
    return false;
  }, [activeTab, stages]);

  const filterFields = useMemo<FilterField[]>(() => {
    const fields: FilterField[] = [
      { name: 'q', type: 'search', labelKey: 'pipeline:filters.q' },
    ];
    if (scope !== 'OWN') {
      fields.push({
        name: 'branchId',
        type: 'branch',
        labelKey: 'pipeline:filters.branchId',
        permission: 'pipeline.application.view',
      });
    }
    fields.push(
      {
        name: 'stageStatus',
        type: 'select',
        labelKey: 'pipeline:filters.stageStatus',
        options: (['PENDING', 'SENT_BACK', 'DONE', 'FAILED'] as StageStatus[]).map((s) => ({
          value: s,
          label: t(`pipeline:stageStatus.${s}`),
        })),
      },
      {
        name: 'status',
        type: 'select',
        labelKey: 'pipeline:filters.status',
        options: (['IN_PROGRESS', 'APPROVED', 'REJECTED', 'DISBURSED'] as ApplicationStatus[]).map((s) => ({
          value: s,
          label: t(`pipeline:status.${s}`),
        })),
      },
      {
        name: 'appliedOn',
        type: 'dateRange',
        labelKey: 'pipeline:filters.appliedOn',
      }
    );
    return fields;
  }, [scope, t]);

  const { values, clearAll, activeCount } = useFilterParams(filterFields);

  const page = Number(searchParams.get('page') ?? '0');
  const size = Number(searchParams.get('size') ?? '20');
  const selectedAppId = searchParams.get('appId') ? Number(searchParams.get('appId')) : null;

  const [rows, setRows] = useState<BusinessApplicationListRow[]>([]);
  const [totalElements, setTotalElements] = useState(0);
  const [loading, setLoading] = useState(false);
  const [listError, setListError] = useState<string | null>(null);

  const [applyOpen, setApplyOpen] = useState(false);
  const [editingApp, setEditingApp] = useState<BusinessApplicationDetail | null>(null);

  const loadList = useCallback(async () => {
    setLoading(true);
    setListError(null);
    try {
      const dateRange = values.appliedOn as { from?: string; to?: string } | undefined;
      const res = await pipelineApi.list({
        stage: activeTab === 'ALL' ? undefined : activeTab,
        stageStatus: (values.stageStatus as StageStatus) || undefined,
        status: (values.status as ApplicationStatus) || undefined,
        branchId: values.branchId ? Number(values.branchId) : undefined,
        q: (values.q as string) || undefined,
        from: dateRange?.from || undefined,
        to: dateRange?.to || undefined,
        page,
        size,
      });
      setRows(res.content);
      setTotalElements(res.totalElements);
    } catch (err) {
      setListError(resolveErrorMessage(toApiError(err), t));
    } finally {
      setLoading(false);
    }
  }, [activeTab, values, page, size, t]);

  useEffect(() => {
    loadList();
  }, [loadList]);

  function setTab(nextTab: string) {
    const next = new URLSearchParams(searchParams);
    next.set('tab', nextTab);
    next.set('page', '0');
    setSearchParams(next);
  }

  function openDrawer(id: number) {
    const next = new URLSearchParams(searchParams);
    next.set('appId', String(id));
    setSearchParams(next);
  }

  function closeDrawer() {
    const next = new URLSearchParams(searchParams);
    next.delete('appId');
    setSearchParams(next);
  }

  return (
    <Stack spacing={2} data-testid="pipeline-page">
      <Stack direction="row" justifyContent="space-between" alignItems="center" flexWrap="wrap" gap={1}>
        <Typography variant="h5" fontWeight={700}>
          {t('pipeline:title')}
        </Typography>
        <Can action="pipeline.apply.act">
          <Button
            variant="contained"
            startIcon={<AddIcon />}
            onClick={() => {
              setEditingApp(null);
              setApplyOpen(true);
            }}
            data-testid="new-application-btn"
          >
            {t('pipeline:newApplication')}
          </Button>
        </Can>
      </Stack>

      {stagesError && <Alert severity="error">{stagesError}</Alert>}

      <Tabs
        value={tabsValue}
        onChange={(_, val) => setTab(val)}
        variant="scrollable"
        scrollButtons="auto"
        data-testid="pipeline-stage-tabs"
      >
        {stages.map((s) => (
          <Tab
            key={s.code}
            value={s.code}
            label={t(`pipeline:tabs.${s.code}`, { defaultValue: s.name })}
            data-testid={`stage-tab-${s.code}`}
          />
        ))}
        <Tab value="ALL" label={t('pipeline:tabs.ALL')} data-testid="stage-tab-ALL" />
      </Tabs>

      <FilterBar fields={filterFields} />

      {loading && <LinearProgress />}
      {listError && <Alert severity="error">{listError}</Alert>}

      {!loading && !listError && rows.length === 0 ? (
        <Paper variant="outlined" sx={{ p: 4, textAlign: 'center' }} data-testid="pipeline-empty-state">
          <Typography variant="body1" color="text.secondary" gutterBottom>
            {t('pipeline:empty.title')}
          </Typography>
          {activeCount > 0 && (
            <Button variant="outlined" size="small" onClick={clearAll} data-testid="clear-filters-btn">
              {t('pipeline:empty.clearFilters')}
            </Button>
          )}
        </Paper>
      ) : isPhone ? (
        <Stack spacing={1.5} data-testid="pipeline-phone-cards">
          {rows.map((row) => (
            <Card key={row.id} variant="outlined">
              <CardActionArea onClick={() => openDrawer(row.id)}>
                <CardContent>
                  <Stack spacing={0.5}>
                    <Stack direction="row" justifyContent="space-between" alignItems="center">
                      <Typography variant="subtitle2" fontWeight={700}>
                        {row.applicationNumber}
                      </Typography>
                      <Chip size="small" label={t(`pipeline:stageStatus.${row.stageStatus}`)} />
                    </Stack>
                    <Typography variant="body2">{row.customerName}</Typography>
                    <Typography variant="body2" color="text.secondary">
                      {row.branchName} · {formatMoney(row.requestedAmount)} ·{' '}
                      {t('pipeline:drawer.tenureMonthsShort', { count: row.tenureMonths })}
                    </Typography>
                    <Typography variant="caption" color="text.secondary">
                      {row.currentStage} · {t(`pipeline:status.${row.status}`)} · {formatDate(row.appliedOn)}
                    </Typography>
                  </Stack>
                </CardContent>
              </CardActionArea>
            </Card>
          ))}
        </Stack>
      ) : (
        <TableContainer component={Paper} variant="outlined">
          <Table size="small">
            <TableHead>
              <TableRow>
                <TableCell>{t('pipeline:columns.applicationNumber')}</TableCell>
                <TableCell>{t('pipeline:columns.customer')}</TableCell>
                <TableCell>{t('pipeline:columns.branch')}</TableCell>
                <TableCell>{t('pipeline:columns.product')}</TableCell>
                <TableCell align="right">{t('pipeline:columns.amount')}</TableCell>
                <TableCell>{t('pipeline:columns.tenure')}</TableCell>
                <TableCell>{t('pipeline:columns.stage')}</TableCell>
                <TableCell>{t('pipeline:columns.stageStatus')}</TableCell>
                <TableCell>{t('pipeline:columns.status')}</TableCell>
                <TableCell>{t('pipeline:columns.appliedOn')}</TableCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {rows.map((row) => (
                <TableRow
                  key={row.id}
                  hover
                  sx={{ cursor: 'pointer' }}
                  onClick={() => openDrawer(row.id)}
                  data-testid={`pipeline-row-${row.id}`}
                >
                  <TableCell>{row.applicationNumber}</TableCell>
                  <TableCell>{row.customerName}</TableCell>
                  <TableCell>{row.branchName}</TableCell>
                  <TableCell>{row.productName}</TableCell>
                  <TableCell align="right">{formatMoney(row.requestedAmount)}</TableCell>
                  <TableCell>{t('pipeline:drawer.tenureMonthsShort', { count: row.tenureMonths })}</TableCell>
                  <TableCell>{row.currentStage}</TableCell>
                  <TableCell>
                    <Chip size="small" label={t(`pipeline:stageStatus.${row.stageStatus}`)} />
                  </TableCell>
                  <TableCell>
                    <Chip
                      size="small"
                      label={t(`pipeline:status.${row.status}`)}
                      color={row.status === 'REJECTED' ? 'error' : row.status === 'DISBURSED' ? 'success' : 'default'}
                    />
                  </TableCell>
                  <TableCell>{formatDate(row.appliedOn)}</TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </TableContainer>
      )}

      <Box>
        <TablePagination
          component="div"
          count={totalElements}
          page={page}
          onPageChange={(_, nextPage) => {
            const next = new URLSearchParams(searchParams);
            next.set('page', String(nextPage));
            setSearchParams(next);
          }}
          rowsPerPage={size}
          onRowsPerPageChange={(e) => {
            const next = new URLSearchParams(searchParams);
            next.set('size', e.target.value);
            next.set('page', '0');
            setSearchParams(next);
          }}
        />
      </Box>

      <ApplyStageForm
        open={applyOpen}
        editing={editingApp}
        onClose={() => setApplyOpen(false)}
        onConflict={async () => {
          if (editingApp) {
            const fresh = await pipelineApi.get(editingApp.id).catch(() => null);
            if (fresh) setEditingApp(fresh);
          }
          await loadList();
        }}
        onSaved={async (saved) => {
          setApplyOpen(false);
          setEditingApp(null);
          await loadList();
          openDrawer(saved.id);
        }}
      />

      <ApplicationDetailDrawer
        applicationId={selectedAppId}
        stages={stages}
        onClose={closeDrawer}
        onChanged={loadList}
        onEditApply={(detail) => {
          setEditingApp(detail);
          setApplyOpen(true);
        }}
      />
    </Stack>
  );
}
