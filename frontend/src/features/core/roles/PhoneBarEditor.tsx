import { useCallback, useEffect, useMemo, useState } from 'react';
import AddIcon from '@mui/icons-material/Add';
import ArrowDownwardIcon from '@mui/icons-material/ArrowDownward';
import ArrowUpwardIcon from '@mui/icons-material/ArrowUpward';
import DeleteOutlineIcon from '@mui/icons-material/DeleteOutline';
import {
  Alert,
  Button,
  Card,
  CardContent,
  Chip,
  FormControl,
  IconButton,
  InputLabel,
  LinearProgress,
  MenuItem,
  Select,
  Stack,
  Typography,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import { useDispatch } from 'react-redux';
import type { AppDispatch } from '../../../app/store';
import { toApiError } from '../../../shared/api/client';
import { resolveErrorMessage } from '../../../shared/api/errorMessage';
import type { ApiFieldError } from '../../../shared/api/types';
import { showNotification } from '../../../shared/notifications/notificationsSlice';
import { Can } from '../auth/Can';
import { rolesApi, type PhoneBarOption } from './rolesApi';

const MAX_SHORTCUTS = 4;

export interface PhoneBarEditorProps {
  roleId: number;
  savedGrantCodes: readonly string[];
  readOnly: boolean;
}

export function PhoneBarEditor({ roleId, savedGrantCodes, readOnly }: PhoneBarEditorProps) {
  const { t } = useTranslation(['roles', 'shell', 'errors']);
  const dispatch = useDispatch<AppDispatch>();

  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [options, setOptions] = useState<PhoneBarOption[]>([]);
  const [itemKeys, setItemKeys] = useState<string[]>([]);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [saveErrors, setSaveErrors] = useState<ApiFieldError[]>([]);
  const [saveBannerError, setSaveBannerError] = useState<string | null>(null);

  const load = useCallback(async () => {
    setLoading(true);
    setLoadError(null);
    try {
      const data = await rolesApi.getPhoneBar(roleId);
      setOptions(data.options);
      setItemKeys(data.itemKeys);
    } catch (err) {
      setLoadError(resolveErrorMessage(toApiError(err), t));
    } finally {
      setLoading(false);
    }
  }, [roleId, t]);

  useEffect(() => {
    void load();
  }, [load]);

  const savedSet = useMemo(() => new Set(savedGrantCodes), [savedGrantCodes]);
  const allowedOptions = useMemo(
    () => options.filter((opt) => savedSet.has(opt.permissionCode)),
    [options, savedSet],
  );
  const allowedByKey = useMemo(
    () => new Map(allowedOptions.map((opt) => [opt.key, opt])),
    [allowedOptions],
  );
  const allByKey = useMemo(
    () => new Map(options.map((opt) => [opt.key, opt])),
    [options],
  );

  function optionLabel(key: string): string {
    const opt = allByKey.get(key);
    if (!opt) return key;
    return t(`shell:${opt.labelKey}`, { defaultValue: opt.label });
  }

  function handleAdd() {
    if (readOnly || itemKeys.length >= MAX_SHORTCUTS) return;
    setItemKeys((prev) => [...prev, '']);
  }

  function handleChange(index: number, nextKey: string) {
    setItemKeys((prev) => prev.map((k, idx) => (idx === index ? nextKey : k)));
  }

  function handleMove(index: number, delta: -1 | 1) {
    const target = index + delta;
    if (target < 0 || target >= itemKeys.length) return;
    setItemKeys((prev) => {
      const copy = [...prev];
      const [moved] = copy.splice(index, 1);
      copy.splice(target, 0, moved);
      return copy;
    });
  }

  function handleRemove(index: number) {
    setItemKeys((prev) => prev.filter((_, idx) => idx !== index));
  }

  async function handleSave() {
    if (readOnly) return;
    setSaving(true);
    setSaveErrors([]);
    setSaveBannerError(null);
    const cleaned = itemKeys.filter((k) => k.trim().length > 0);
    try {
      const updated = await rolesApi.putPhoneBar(roleId, cleaned);
      setOptions(updated.options);
      setItemKeys(updated.itemKeys);
      dispatch(showNotification({ severity: 'success', message: t('roles:phoneBar.saved') }));
    } catch (err) {
      const apiErr = toApiError(err);
      if (apiErr.errors && apiErr.errors.length > 0) {
        setSaveErrors(apiErr.errors);
      } else {
        setSaveBannerError(resolveErrorMessage(apiErr, t));
      }
    } finally {
      setSaving(false);
    }
  }

  return (
    <Card data-testid="phone-bar-card">
      <CardContent>
        <Stack spacing={2}>
          <Stack direction="row" justifyContent="space-between" alignItems="center" flexWrap="wrap" gap={1}>
            <Typography variant="h6" fontWeight={600}>
              {t('roles:phoneBar.title')}
            </Typography>
            {!readOnly && (
              <Can action="role.edit">
                <Button
                  type="button"
                  variant="outlined"
                  disabled={loading || saving}
                  onClick={() => void handleSave()}
                >
                  {t('roles:phoneBar.save')}
                </Button>
              </Can>
            )}
          </Stack>

          <Typography variant="body2" color="text.secondary">
            {t('roles:phoneBar.hint')}
          </Typography>

          {loading && <LinearProgress />}
          {loadError && <Alert severity="error">{loadError}</Alert>}
          {saveBannerError && <Alert severity="error">{saveBannerError}</Alert>}
          {saveErrors.length > 0 && (
            <Alert severity="error">
              <Stack spacing={0.5}>
                {saveErrors.map((err, idx) => (
                  <Typography key={`${err.code}-${idx}`} variant="body2">
                    {t(`errors:${err.code}`, { defaultValue: err.message })}
                  </Typography>
                ))}
              </Stack>
            </Alert>
          )}

          {itemKeys.length === 0 && !loading ? (
            <Typography variant="body2" color="text.secondary">
              {t('roles:phoneBar.empty')}
            </Typography>
          ) : (
            <Stack spacing={1.5}>
              {itemKeys.map((key, idx) => {
                const isStoredNotGranted = key.length > 0 && !allowedByKey.has(key);
                const selectOptions = isStoredNotGranted
                  ? [
                      ...allowedOptions,
                      allByKey.get(key) ?? {
                        key,
                        labelKey: `menu.${key}`,
                        label: key,
                        icon: 'circle',
                        permissionCode: '',
                        loanType: 'BOTH' as const,
                      },
                    ]
                  : allowedOptions;

                return (
                  <Stack
                    key={`slot-${idx}`}
                    direction="row"
                    spacing={1}
                    alignItems="center"
                    data-testid={`phone-bar-slot-${idx + 1}`}
                  >
                    <Typography variant="body2" fontWeight={600} sx={{ minWidth: 24 }}>
                      {idx + 1}.
                    </Typography>
                    <FormControl size="small" fullWidth disabled={readOnly || saving}>
                      <InputLabel id={`phone-bar-label-${idx}`}>
                        {t('roles:phoneBar.slotLabel', { slot: idx + 1 })}
                      </InputLabel>
                      <Select
                        labelId={`phone-bar-label-${idx}`}
                        label={t('roles:phoneBar.slotLabel', { slot: idx + 1 })}
                        value={key}
                        onChange={(e) => handleChange(idx, e.target.value)}
                      >
                        {selectOptions.map((opt) => (
                          <MenuItem key={opt.key} value={opt.key}>
                            {optionLabel(opt.key)}
                          </MenuItem>
                        ))}
                      </Select>
                    </FormControl>

                    {isStoredNotGranted && (
                      <Chip
                        size="small"
                        color="warning"
                        label={t('roles:phoneBar.notGrantedSkipped')}
                      />
                    )}

                    {!readOnly && (
                      <>
                        <IconButton
                          size="small"
                          aria-label={t('roles:phoneBar.moveUp', { slot: idx + 1 })}
                          disabled={idx === 0 || saving}
                          onClick={() => handleMove(idx, -1)}
                        >
                          <ArrowUpwardIcon fontSize="small" />
                        </IconButton>
                        <IconButton
                          size="small"
                          aria-label={t('roles:phoneBar.moveDown', { slot: idx + 1 })}
                          disabled={idx === itemKeys.length - 1 || saving}
                          onClick={() => handleMove(idx, 1)}
                        >
                          <ArrowDownwardIcon fontSize="small" />
                        </IconButton>
                        <IconButton
                          size="small"
                          aria-label={t('roles:phoneBar.remove', { slot: idx + 1 })}
                          disabled={saving}
                          onClick={() => handleRemove(idx)}
                        >
                          <DeleteOutlineIcon fontSize="small" />
                        </IconButton>
                      </>
                    )}
                  </Stack>
                );
              })}
            </Stack>
          )}

          {!readOnly && (
            <Can action="role.edit">
              <Stack direction="row">
                <Button
                  type="button"
                  size="small"
                  startIcon={<AddIcon />}
                  disabled={itemKeys.length >= MAX_SHORTCUTS || loading || saving}
                  onClick={handleAdd}
                >
                  {t('roles:phoneBar.add')}
                </Button>
              </Stack>
            </Can>
          )}
        </Stack>
      </CardContent>
    </Card>
  );
}
