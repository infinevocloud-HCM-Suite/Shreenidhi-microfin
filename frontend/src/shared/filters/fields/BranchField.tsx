import { FormControl, InputLabel, MenuItem, Select } from '@mui/material';
import { useTranslation } from 'react-i18next';
import type { BranchOption } from '../types';

interface BranchFieldProps {
  labelKey: string;
  branches: BranchOption[];
  value: string | null;
  onChange: (next: string | null) => void;
}

export function BranchField({ labelKey, branches, value, onChange }: BranchFieldProps) {
  const { t } = useTranslation(['shared', 'common']);
  const labelId = `filter-branch-${labelKey}`;

  if (branches.length <= 1) {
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
