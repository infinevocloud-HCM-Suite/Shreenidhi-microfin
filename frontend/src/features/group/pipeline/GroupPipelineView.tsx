import { useCallback, useEffect, useMemo, useState } from 'react';
import AddIcon from '@mui/icons-material/Add';
import {
  Alert,
  Box,
  Button,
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
import { Can } from '../../core/auth/Can';
import { pipelineApi } from '../../business/pipeline/pipelineApi';
import type { ApplicationStatus, StageInfo, StageStatus } from '../../business/pipeline/types';
import { GroupApplicationDetailDrawer } from './GroupApplicationDetailDrawer';
import { GroupApplyStageForm } from './GroupApplyStageForm';
import { groupPipelineApi } from './groupPipelineApi';
import type { GroupApplicationDetail, GroupApplicationListRow } from './types';

export function GroupPipelineView() {
  const { t } = useTranslation(['pipeline', 'errors']);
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

  const { values } = useFilterParams(filterFields);
  const page = Number(searchParams.get('page') ?? '0');
  const size = Number(searchParams.get('size') ?? '20');
  const selectedAppId = searchParams.get('appId') ? Number(searchParams.get('appId')) : null;

  const [rows, setRows] = useState<GroupApplicationListRow[]>([]);
  const [totalElements, setTotalElements] = useState(0);
  const [loading, setLoading] = useState(false);
  const [listError, setListError] = useState<string | null>(null);
  const [applyOpen, setApplyOpen] = useState(false);
  const [editingApp, setEditingApp] = useState<GroupApplicationDetail | null>(null);

  const loadList = useCallback(async () => {
    setLoading(true);
    setListError(null);
    try {
      const dateRange = values.appliedOn as { from?: string; to?: string } | undefined;
      const res = await groupPipelineApi.list({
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

  function openDrawer(id: number, nextTab?: string) {
    const next = new URLSearchParams(searchParams);
    if (nextTab) next.set('tab', nextTab);
    next.set('appId', String(id));
    setSearchParams(next);
  }

  function closeDrawer() {
    const next = new URLSearchParams(searchParams);
    next.delete('appId');
    setSearchParams(next);
  }

  return (
    <Stack spacing={2} data-testid="group-pipeline-page">
      <Stack direction="row" justifyContent="space-between" alignItems="center" flexWrap="wrap" gap={1}>
        <Typography variant="h5">{t('pipeline:title')}</Typography>
        <Can action="pipeline.apply.act">
          <Button
            variant="contained"
            startIcon={<AddIcon />}
            data-testid="new-group-application-btn"
            onClick={() => {
              setEditingApp(null);
              setApplyOpen(true);
            }}
          >
            {t('pipeline:group.newApplication')}
          </Button>
        </Can>
      </Stack>

      {stagesError && <Alert severity="error">{stagesError}</Alert>}

      <Paper variant="outlined">
        <Tabs
          value={activeTab === 'ALL' || stages.some((s) => s.code === activeTab) ? activeTab : false}
          onChange={(_, val) => setTab(val)}
          variant="scrollable"
          scrollButtons="auto"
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
      </Paper>

      <FilterBar fields={filterFields} />

      {loading && <LinearProgress />}
      {listError && <Alert severity="error">{listError}</Alert>}

      <TableContainer component={Paper} variant="outlined">
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>{t('pipeline:columns.applicationNumber')}</TableCell>
              <TableCell>{t('pipeline:group.member')}</TableCell>
              <TableCell>{t('pipeline:group.centre')}</TableCell>
              <TableCell>{t('pipeline:group.product')}</TableCell>
              <TableCell align="right">{t('pipeline:columns.amount')}</TableCell>
              <TableCell>{t('pipeline:columns.stage')}</TableCell>
              <TableCell>{t('pipeline:columns.status')}</TableCell>
              <TableCell>{t('pipeline:columns.appliedOn')}</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {rows.map((r) => (
              <TableRow key={r.id} hover sx={{ cursor: 'pointer' }} onClick={() => openDrawer(r.id)}>
                <TableCell>{r.applicationNumber}</TableCell>
                <TableCell>
                  <Box>
                    <Typography variant="body2">{r.memberName ?? '—'}</Typography>
                    <Typography variant="caption" color="text.secondary">
                      {r.memberNumber}
                    </Typography>
                  </Box>
                </TableCell>
                <TableCell>{r.centreName ?? '—'}</TableCell>
                <TableCell>{r.productName ?? '—'}</TableCell>
                <TableCell align="right">{formatMoney(r.requestedAmount)}</TableCell>
                <TableCell>
                  <Chip
                    size="small"
                    label={`${r.currentStage ? t(`pipeline:tabs.${r.currentStage}`, { defaultValue: r.currentStage }) : '—'} (${t(`pipeline:stageStatus.${r.stageStatus}`)})`}
                  />
                </TableCell>
                <TableCell>
                  <Chip size="small" label={t(`pipeline:status.${r.status}`)} />
                </TableCell>
                <TableCell>{formatDate(r.appliedOn)}</TableCell>
              </TableRow>
            ))}
            {rows.length === 0 && !loading && (
              <TableRow>
                <TableCell colSpan={8} align="center">
                  {t('pipeline:empty.title')}
                </TableCell>
              </TableRow>
            )}
          </TableBody>
        </Table>
        <TablePagination
          component="div"
          count={totalElements}
          page={page}
          rowsPerPage={size}
          rowsPerPageOptions={[10, 20, 50]}
          onPageChange={(_, nextPage) => {
            const next = new URLSearchParams(searchParams);
            next.set('page', String(nextPage));
            setSearchParams(next);
          }}
          onRowsPerPageChange={(e) => {
            const next = new URLSearchParams(searchParams);
            next.set('size', e.target.value);
            next.set('page', '0');
            setSearchParams(next);
          }}
        />
      </TableContainer>

      <GroupApplyStageForm
        open={applyOpen}
        editing={editingApp}
        onClose={() => setApplyOpen(false)}
        onSaved={(saved) => {
          loadList();
          openDrawer(saved.id, saved.currentStage ?? undefined);
        }}
      />

      <GroupApplicationDetailDrawer
        applicationId={selectedAppId}
        onClose={closeDrawer}
        onChanged={loadList}
        onEditResubmit={(app) => {
          setEditingApp(app);
          setApplyOpen(true);
        }}
      />
    </Stack>
  );
}
