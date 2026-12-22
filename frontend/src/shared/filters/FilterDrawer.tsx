import { Button, Divider, Drawer, Stack, Typography } from '@mui/material';
import { useTranslation } from 'react-i18next';
import { BranchField } from './fields/BranchField';
import { DateRangeField } from './fields/DateRangeField';
import { SelectField } from './fields/SelectField';
import type { BranchOption, DataScope, FilterField, FilterValue, FilterValues } from './types';

interface FilterDrawerProps {
  open: boolean;
  fields: FilterField[];
  draft: FilterValues;
  branchesByField: Record<string, BranchOption[]>;
  scopeByField: Record<string, DataScope | null>;
  onDraftChange: (patch: Record<string, FilterValue>) => void;
  onClear: () => void;
  onApply: () => void;
  onClose: () => void;
}

export function FilterDrawer({
  open,
  fields,
  draft,
  branchesByField,
  scopeByField,
  onDraftChange,
  onClear,
  onApply,
  onClose,
}: FilterDrawerProps) {
  const { t } = useTranslation(['shared']);

  return (
    <Drawer anchor="bottom" open={open} onClose={onClose}>
      <Stack spacing={2} sx={{ p: 2.5 }}>
        <Typography variant="h6">{t('shared:filters.filtersButton')}</Typography>
        <Divider />

        {fields.map((field) => {
          if (field.type === 'search') return null;
          if (field.type === 'select') {
            return (
              <SelectField
                key={field.name}
                labelKey={field.labelKey}
                options={field.options ?? []}
                multiple={field.multiple}
                value={draft[field.name] ?? null}
                onChange={(next) => onDraftChange({ [field.name]: next })}
              />
            );
          }
          if (field.type === 'branch') {
            return (
              <BranchField
                key={field.name}
                labelKey={field.labelKey}
                branches={branchesByField[field.name] ?? []}
                scope={scopeByField[field.name] ?? null}
                value={typeof draft[field.name] === 'string' ? (draft[field.name] as string) : null}
                onChange={(next) => onDraftChange({ [field.name]: next })}
              />
            );
          }
          if (field.type === 'dateRange') {
            const fromKey = field.fromName ?? 'from';
            const toKey = field.toName ?? 'to';
            return (
              <DateRangeField
                key={field.name}
                labelKey={field.labelKey}
                fromLabelKey={field.fromLabelKey}
                toLabelKey={field.toLabelKey}
                fromValue={typeof draft[fromKey] === 'string' ? (draft[fromKey] as string) : null}
                toValue={typeof draft[toKey] === 'string' ? (draft[toKey] as string) : null}
                maxSpanDays={field.maxSpanDays}
                onChange={(from, to) => onDraftChange({ [fromKey]: from, [toKey]: to })}
              />
            );
          }
          if (field.type === 'custom' && field.render) {
            return (
              <div key={field.name}>
                {field.render({
                  value: draft[field.name] ?? null,
                  onChange: (next) => onDraftChange({ [field.name]: next }),
                })}
              </div>
            );
          }
          return null;
        })}

        <Stack direction="row" spacing={1.5} justifyContent="flex-end" sx={{ pt: 1 }}>
          <Button variant="text" onClick={onClear}>
            {t('shared:filters.clear')}
          </Button>
          <Button variant="contained" onClick={onApply}>
            {t('shared:filters.apply')}
          </Button>
        </Stack>
      </Stack>
    </Drawer>
  );
}
