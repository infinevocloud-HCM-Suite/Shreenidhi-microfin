import { FormControl, InputLabel, MenuItem, Select } from '@mui/material';
import { useTranslation } from 'react-i18next';
import type { BranchOption, DataScope } from '../types';
import { shouldHideBranchField } from './branchVisibility';

interface BranchFieldProps {
  labelKey: string;
  branches: BranchOption[];
  scope?: DataScope | null;
  value: string | null;
  onChange: (next: string | null) => void;
}

export function BranchField({
  labelKey,
  branches,
  scope = null,
  value,
  onChange,
}: BranchFieldProps) {
  const { t } = useTranslation(['shared', 'common']);
  const labelId = `filter-branch-${labelKey}`;

  if (shouldHideBranchField(branches, scope)) {
    return null;
  }

  const currentValue = value && branches.some((b) => String(b.id) === value) ? value : '';

  return (
    <FormControl size="small" sx={{ minWidth: 180 }}>
      <InputLabel id={labelId}>{t(labelKey)}</InputLabel>
      <Select<string>
        labelId={labelId}
        label={t(labelKey)}
        value={currentValue}
        onChange={(e) => onChange(e.target.value || null)}
      >
        <MenuItem value="">{t('shared:filters.allBranches')}</MenuItem>
        {branches.map((branch) => (
          <MenuItem key={branch.id} value={String(branch.id)}>
            {branch.name}
          </MenuItem>
        ))}
      </Select>
    </FormControl>
  );
}
