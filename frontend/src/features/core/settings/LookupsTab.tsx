import { useCallback, useEffect, useState } from 'react';
import {
  Alert,
  Button,
  Chip,
  LinearProgress,
  List,
  ListItemButton,
  ListItemIcon,
  ListItemText,
  Stack,
  Switch,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableRow,
  TextField,
  Tooltip,
  Typography,
} from '@mui/material';
import LockIcon from '@mui/icons-material/Lock';
import { useTranslation } from 'react-i18next';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import { Can } from '../auth/Can';
import { useCan } from '../auth/useCan';
import { settingsApi, type LookupTypeDto, type LookupValueDto } from './api';

export function LookupsTab() {
  const { t } = useTranslation(['settings', 'errors']);
  const canEdit = useCan('settings.lookup.edit');

  const [types, setTypes] = useState<LookupTypeDto[]>([]);
  const [loading, setLoading] = useState(true);
  const [selectedCode, setSelectedCode] = useState<string>('');
  const [newCode, setNewCode] = useState('');
  const [newLabel, setNewLabel] = useState('');
  const [newOrder, setNewOrder] = useState('1');
  const [drafts, setDrafts] = useState<
    Record<number, { label: string; sortOrder: string; active: boolean }>
  >({});
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  const load = useCallback(async () => {
    setErrorMsg(null);
    setLoading(true);
    try {
      const data = await settingsApi.listLookups();
      setTypes(data);
      setSelectedCode((prev) => prev || data[0]?.code || '');
      const nextDrafts: Record<number, { label: string; sortOrder: string; active: boolean }> = {};
      data.forEach((lt) =>
        lt.values.forEach((v) => {
          nextDrafts[v.id] = {
            label: v.label,
            sortOrder: String(v.sortOrder),
            active: v.active,
          };
        }),
      );
      setDrafts(nextDrafts);
    } catch (err) {
      setErrorMsg(resolveErrorMessage(toApiError(err), t));
    } finally {
      setLoading(false);
    }
  }, [t]);

  useEffect(() => {
    void load();
  }, [load]);

  const currentType = types.find((lt) => lt.code === selectedCode) ?? types[0] ?? null;

  const handleAdd = async () => {
    if (!currentType) return;
    setErrorMsg(null);
    try {
      await settingsApi.addLookupValue(currentType.code, {
        code: newCode.trim(),
        label: newLabel.trim(),
        sortOrder: Number(newOrder) || 0,
      });
      setNewCode('');
      setNewLabel('');
      await load();
    } catch (err) {
      const apiErr = toApiError(err);
      setErrorMsg(apiErr.detail || resolveErrorMessage(apiErr, t));
    }
  };

  const handleSaveValue = async (v: LookupValueDto) => {
    if (!currentType) return;
    const d = drafts[v.id];
    if (!d) return;
    setErrorMsg(null);
    try {
      await settingsApi.updateLookupValue(currentType.code, v.id, {
        label: d.label.trim(),
        sortOrder: Number(d.sortOrder) || 0,
        active: d.active,
        version: v.version,
      });
      await load();
    } catch (err) {
      const apiErr = toApiError(err);
      setErrorMsg(apiErr.detail || resolveErrorMessage(apiErr, t));
    }
  };

  return (
    <Stack spacing={2}>
      {loading && <LinearProgress />}
      {errorMsg && <Alert severity="error">{errorMsg}</Alert>}

      <Stack direction={{ xs: 'column', md: 'row' }} spacing={2} alignItems="flex-start">
        <List dense sx={{ minWidth: 240, border: '1px solid', borderColor: 'divider', borderRadius: 1 }}>
          {types.map((lt) => (
            <ListItemButton
              key={lt.code}
              selected={lt.code === currentType?.code}
              onClick={() => setSelectedCode(lt.code)}
            >
              <ListItemText primary={lt.name} secondary={lt.code} />
              {!lt.editable && (
                <ListItemIcon sx={{ minWidth: 24 }}>
                  <Tooltip title={t('settings:lists.lockedTooltip')}>
                    <LockIcon fontSize="small" data-testid={`lookup-lock-${lt.code}`} />
                  </Tooltip>
                </ListItemIcon>
              )}
            </ListItemButton>
          ))}
        </List>

        {currentType && (
          <Stack spacing={2} flex={1} width="100%">
            <Stack direction="row" spacing={1} alignItems="center">
              <Typography variant="subtitle1" fontWeight={600}>
                {currentType.name}
              </Typography>
              {!currentType.editable && (
                <LockIcon fontSize="small" color="action" data-testid="selected-lookup-lock" />
              )}
            </Stack>

            {currentType.editable && (
              <Can action="settings.lookup.edit">
                <Stack direction="row" spacing={1} flexWrap="wrap" useFlexGap alignItems="center">
                  <TextField
                    size="small"
                    label={t('settings:lists.code')}
                    value={newCode}
                    onChange={(e) => setNewCode(e.target.value)}
                  />
                  <TextField
                    size="small"
                    label={t('settings:lists.label')}
                    value={newLabel}
                    onChange={(e) => setNewLabel(e.target.value)}
                  />
                  <TextField
                    size="small"
                    label={t('settings:lists.sortOrder')}
                    value={newOrder}
                    onChange={(e) => setNewOrder(e.target.value)}
                    sx={{ width: 90 }}
                  />
                  <Button
                    variant="contained"
                    disabled={!newCode.trim() || !newLabel.trim()}
                    onClick={() => void handleAdd()}
                  >
                    {t('settings:lists.addValue')}
                  </Button>
                </Stack>
              </Can>
            )}

            <TableContainer>
              <Table size="small">
                <TableHead>
                  <TableRow>
                    <TableCell>{t('settings:lists.code')}</TableCell>
                    <TableCell>{t('settings:lists.label')}</TableCell>
                    <TableCell>{t('settings:lists.sortOrder')}</TableCell>
                    <TableCell>{t('settings:lists.status')}</TableCell>
                    <TableCell align="right" />
                  </TableRow>
                </TableHead>
                <TableBody>
                  {currentType.values.map((v) => {
                    const d = drafts[v.id];
                    const displayLabel = t(`settings:lookup.${currentType.code}.${v.code}`, {
                      defaultValue: v.label,
                    });
                    return (
                      <TableRow key={v.id}>
                        <TableCell>{v.code}</TableCell>
                        <TableCell>
                          {canEdit ? (
                            <TextField
                              size="small"
                              value={d?.label ?? displayLabel}
                              onChange={(e) =>
                                setDrafts((prev) => ({
                                  ...prev,
                                  [v.id]: { ...prev[v.id], label: e.target.value },
                                }))
                              }
                            />
                          ) : (
                            displayLabel
                          )}
                        </TableCell>
                        <TableCell>
                          {canEdit ? (
                            <TextField
                              size="small"
                              value={d?.sortOrder ?? String(v.sortOrder)}
                              onChange={(e) =>
                                setDrafts((prev) => ({
                                  ...prev,
                                  [v.id]: { ...prev[v.id], sortOrder: e.target.value },
                                }))
                              }
                              sx={{ width: 80 }}
                            />
                          ) : (
                            v.sortOrder
                          )}
                        </TableCell>
                        <TableCell>
                          {canEdit && currentType.editable ? (
                            <Switch
                              checked={d?.active ?? v.active}
                              onChange={(e) =>
                                setDrafts((prev) => ({
                                  ...prev,
                                  [v.id]: { ...prev[v.id], active: e.target.checked },
                                }))
                              }
                            />
                          ) : (
                            <Chip
                              size="small"
                              label={
                                v.active
                                  ? t('settings:lists.active')
                                  : t('settings:lists.inactive')
                              }
                            />
                          )}
                        </TableCell>
                        <TableCell align="right">
                          <Can action="settings.lookup.edit">
                            <Button size="small" onClick={() => void handleSaveValue(v)}>
                              {t('settings:actions.save')}
                            </Button>
                          </Can>
                        </TableCell>
                      </TableRow>
                    );
                  })}
                </TableBody>
              </Table>
            </TableContainer>
          </Stack>
        )}
      </Stack>
    </Stack>
  );
}
