import { useMemo, useState } from 'react';
import { Badge, Box, Button, Stack, useMediaQuery, useTheme } from '@mui/material';
import FilterListIcon from '@mui/icons-material/FilterList';
import { useTranslation } from 'react-i18next';
import { BranchField } from './fields/BranchField';
import { DateRangeField } from './fields/DateRangeField';
import { SearchField } from './fields/SearchField';
import { SelectField } from './fields/SelectField';
import { FilterDrawer } from './FilterDrawer';
import type { BranchOption, DataScope, FilterField, FilterValue, FilterValues } from './types';
import { countActiveFilters, useFilterParams } from './useFilterParams';
import { useMyBranches } from './useMyBranches';

interface FilterBarProps {
  fields: FilterField[];
}

export function FilterBar({ fields }: FilterBarProps) {
  const { t } = useTranslation(['shared']);
  const theme = useTheme();
  const isPhone = useMediaQuery(theme.breakpoints.down('md'));
  const { values, setPatch, clearAll, activeCount } = useFilterParams(fields);

  const branchField = useMemo(() => fields.find((f) => f.type === 'branch'), [fields]);
  const { branches, scope } = useMyBranches(branchField?.permission, Boolean(branchField));

  const branchesByField = useMemo<Record<string, BranchOption[]>>(() => {
    if (!branchField) return {};
    return { [branchField.name]: branches };
  }, [branchField, branches]);

  const scopeByField = useMemo<Record<string, DataScope | null>>(() => {
    if (!branchField) return {};
    return { [branchField.name]: scope };
  }, [branchField, scope]);

  const [drawerOpen, setDrawerOpen] = useState(false);
  const [draft, setDraft] = useState<FilterValues>(values);

  const nonSearchActiveCount = useMemo(
    () => countActiveFilters(values, fields, true),
    [values, fields],
  );
  const hasDrawerFields = fields.some((f) => f.type !== 'search');
  const searchField = fields.find((f) => f.type === 'search');

  function openDrawer() {
    setDraft(values);
    setDrawerOpen(true);
  }

  function renderDesktopField(field: FilterField) {
    if (field.type === 'search') {
      return (
        <SearchField
          key={field.name}
          labelKey={field.labelKey}
          value={typeof values[field.name] === 'string' ? (values[field.name] as string) : ''}
          onCommit={(next) => setPatch({ [field.name]: next })}
        />
      );
    }
    if (field.type === 'select') {
      return (
        <SelectField
          key={field.name}
          labelKey={field.labelKey}
          options={field.options ?? []}
          multiple={field.multiple}
          value={values[field.name] ?? null}
          onChange={(next) => setPatch({ [field.name]: next })}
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
          value={typeof values[field.name] === 'string' ? (values[field.name] as string) : null}
          onChange={(next) => setPatch({ [field.name]: next })}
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
          fromValue={typeof values[fromKey] === 'string' ? (values[fromKey] as string) : null}
          toValue={typeof values[toKey] === 'string' ? (values[toKey] as string) : null}
          maxSpanDays={field.maxSpanDays}
          onChange={(from, to) => setPatch({ [fromKey]: from, [toKey]: to })}
        />
      );
    }
    if (field.type === 'custom' && field.render) {
      return (
        <Box key={field.name}>
          {field.render({
            value: values[field.name] ?? null,
            onChange: (next) => setPatch({ [field.name]: next }),
          })}
        </Box>
      );
    }
    return null;
  }

  if (isPhone) {
    return (
      <>
        <Stack direction="row" spacing={1.5} alignItems="center">
          {searchField ? (
            <SearchField
              labelKey={searchField.labelKey}
              value={typeof values[searchField.name] === 'string' ? (values[searchField.name] as string) : ''}
              onCommit={(next) => setPatch({ [searchField.name]: next })}
            />
          ) : null}
          {hasDrawerFields ? (
            <Badge badgeContent={nonSearchActiveCount} color="primary" data-testid="filters-badge">
              <Button
                variant="outlined"
                startIcon={<FilterListIcon />}
                onClick={openDrawer}
              >
                {t('shared:filters.filtersButton')}
              </Button>
            </Badge>
          ) : null}
        </Stack>

        <FilterDrawer
          open={drawerOpen}
          fields={fields}
          draft={draft}
          branchesByField={branchesByField}
          scopeByField={scopeByField}
          onDraftChange={(patch: Record<string, FilterValue>) =>
            setDraft((prev) => ({ ...prev, ...patch }))
          }
          onClear={() => {
            clearAll();
            setDrawerOpen(false);
          }}
          onApply={() => {
            setPatch(draft);
            setDrawerOpen(false);
          }}
          onClose={() => setDrawerOpen(false)}
        />
      </>
    );
  }

  return (
    <Stack direction="row" spacing={1.5} flexWrap="wrap" useFlexGap alignItems="flex-start">
      {fields.map(renderDesktopField)}
      {activeCount > 0 ? (
        <Button variant="text" onClick={clearAll} sx={{ alignSelf: 'center' }}>
          {t('shared:filters.clear')}
        </Button>
      ) : null}
    </Stack>
  );
}
